"""Télécommande du cours interactif — programme à lancer sur le PC (Windows).

Reçoit les ordres du téléphone (Wi-Fi) et appuie sur la touche correspondante,
dans la fenêtre active (le cours ouvert dans le navigateur).
"""
import ctypes
import http.server
import socket
import socketserver
import threading
import urllib.parse

PORT = 8765
PORT_DECOUVERTE = 8766
PORT_SOURIS = 8767

# action -> (code de touche virtuelle Windows, touche étendue ?)
TOUCHES = {
    "next":   (0x22, True),   # Page suivante
    "prev":   (0x21, True),   # Page précédente
    "full":   (0x74, False),  # F5
    "esc":    (0x1B, False),  # Échap
    "draw":   (0x42, False),  # B : qui répond ?
    "reveal": (0x52, False),  # R : révéler
    "chrono": (0x43, False),  # C : chrono 1 min
}
NOMS = {"next": "Suivant", "prev": "Retour", "full": "Plein écran", "esc": "Échap",
        "draw": "Qui répond ?", "reveal": "Révéler", "chrono": "Chrono"}


def appuyer(vk, etendue, ctrl=False):
    user32 = ctypes.windll.user32
    drapeau = 0x0001 if etendue else 0
    if ctrl:
        user32.keybd_event(0x11, 0, 0, 0)
    user32.keybd_event(vk, 0, drapeau, 0)
    user32.keybd_event(vk, 0, drapeau | 0x0002, 0)
    if ctrl:
        user32.keybd_event(0x11, 0, 0x0002, 0)


# ---------- souris ----------
SOURIS = {"left": (0x0002, 0x0004), "right": (0x0008, 0x0010)}


def souris(drapeau, dx=0, dy=0, donnees=0):
    ctypes.windll.user32.mouse_event(drapeau, int(dx), int(dy), int(donnees), 0)


def clic(b):
    if b in SOURIS:
        bas, haut = SOURIS[b]
        souris(bas)
        souris(haut)
    elif b == "ldown":
        souris(0x0002)
    elif b == "lup":
        souris(0x0004)


def ecouter_souris():
    """Mouvements et défilement en UDP (rapide) : « M dx dy » ou « W delta »."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.bind(("", PORT_SOURIS))
    while True:
        donnees, _ = s.recvfrom(64)
        try:
            p = donnees.decode("ascii").split()
            if p[0] == "M":
                souris(0x0001, int(p[1]), int(p[2]))
            elif p[0] == "W":
                souris(0x0800, 0, 0, int(p[1]))
        except (ValueError, IndexError, UnicodeDecodeError):
            pass


# ---------- texte (Unicode : accents, arabe…) ----------
class KEYBDINPUT(ctypes.Structure):
    _fields_ = [("wVk", ctypes.c_ushort), ("wScan", ctypes.c_ushort), ("dwFlags", ctypes.c_ulong),
                ("time", ctypes.c_ulong), ("dwExtraInfo", ctypes.c_size_t)]


class MOUSEINPUT(ctypes.Structure):
    _fields_ = [("dx", ctypes.c_long), ("dy", ctypes.c_long), ("mouseData", ctypes.c_ulong),
                ("dwFlags", ctypes.c_ulong), ("time", ctypes.c_ulong), ("dwExtraInfo", ctypes.c_size_t)]


class _UNION(ctypes.Union):
    _fields_ = [("ki", KEYBDINPUT), ("mi", MOUSEINPUT)]


class INPUT(ctypes.Structure):
    _fields_ = [("type", ctypes.c_ulong), ("u", _UNION)]


def taper(texte):
    for ch in texte:
        if ch == "\n":
            appuyer(0x0D, False)
            continue
        if ch == "\t":
            appuyer(0x09, False)
            continue
        octets = ch.encode("utf-16-le")
        for i in range(0, len(octets), 2):
            unite = int.from_bytes(octets[i:i + 2], "little")
            for drapeau in (0x0004, 0x0004 | 0x0002):   # KEYEVENTF_UNICODE (+ KEYUP)
                entree = INPUT(type=1, u=_UNION(ki=KEYBDINPUT(0, unite, drapeau, 0, 0)))
                ctypes.windll.user32.SendInput(1, ctypes.byref(entree), ctypes.sizeof(INPUT))


SPECIALES = {
    "enter": (0x0D, False, False), "backspace": (0x08, False, False), "tab": (0x09, False, False),
    "esc": (0x1B, False, False), "left": (0x25, True, False), "up": (0x26, True, False),
    "right": (0x27, True, False), "down": (0x28, True, False),
    "undo": (0x5A, False, True), "copy": (0x43, False, True), "paste": (0x56, False, True),
    "all": (0x41, False, True),
}


class Gestionnaire(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        url = urllib.parse.urlparse(self.path)
        q = urllib.parse.parse_qs(url.query, keep_blank_values=True)
        action = q.get("a", [""])[0]
        code, texte = 200, b"ok"
        if url.path == "/c" and q.get("b", [""])[0] in ("left", "right", "ldown", "lup"):
            clic(q["b"][0])
        elif url.path == "/t" and "s" in q:
            taper(q["s"][0])
            print("  > texte :", q["s"][0][:40])
        elif url.path == "/key" and q.get("k", [""])[0] in SPECIALES:
            vk, ext, ctrl = SPECIALES[q["k"][0]]
            appuyer(vk, ext, ctrl)
        elif url.path == "/k" and (action == "ping" or action in TOUCHES):
            if action == "ping":
                print("  Téléphone connecté :", self.client_address[0])
            else:
                appuyer(*TOUCHES[action])
                print("  >", NOMS[action])
        else:
            code, texte = 400, b"action inconnue"
        self.send_response(code)
        self.send_header("Content-Type", "text/plain")
        self.send_header("Content-Length", str(len(texte)))
        self.end_headers()
        self.wfile.write(texte)

    def log_message(self, *args):
        pass


class Serveur(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True
    allow_reuse_address = True


def repondre_decouverte():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.bind(("", PORT_DECOUVERTE))
    nom = socket.gethostname()
    while True:
        donnees, adresse = s.recvfrom(256)
        if donnees.startswith(b"COURS?"):
            s.sendto(("COURS-PC " + nom).encode("utf-8"), adresse)


def adresses_locales():
    ips = set()
    try:
        for ip in socket.gethostbyname_ex(socket.gethostname())[2]:
            if not ip.startswith("127."):
                ips.add(ip)
    except OSError:
        pass
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("10.255.255.255", 1))
        ips.add(s.getsockname()[0])
        s.close()
    except OSError:
        pass
    return sorted(ips)


def main():
    try:
        ctypes.windll.kernel32.SetConsoleTitleW("Télécommande du cours")
    except AttributeError:
        print("Ce programme fonctionne sous Windows.")
        return
    threading.Thread(target=repondre_decouverte, daemon=True).start()
    threading.Thread(target=ecouter_souris, daemon=True).start()
    serveur = Serveur(("0.0.0.0", PORT), Gestionnaire)
    print("=" * 52)
    print("  TÉLÉCOMMANDE DU COURS : PRÊTE")
    print("=" * 52)
    print("  Adresse(s) de ce PC :", ", ".join(adresses_locales()) or "inconnue")
    print("  Sur le téléphone : Télécommande > Wi-Fi > Chercher le PC")
    print("  Modes : Cours, Souris (pavé tactile) et Clavier")
    print("  Cliquez une fois dans la page du cours, puis laissez")
    print("  cette fenêtre ouverte pendant toute la séance.")
    print("-" * 52)
    serveur.serve_forever()


if __name__ == "__main__":
    main()
