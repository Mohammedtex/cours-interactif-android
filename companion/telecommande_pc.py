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


def appuyer(vk, etendue):
    user32 = ctypes.windll.user32
    drapeau = 0x0001 if etendue else 0
    user32.keybd_event(vk, 0, drapeau, 0)
    user32.keybd_event(vk, 0, drapeau | 0x0002, 0)


class Gestionnaire(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        url = urllib.parse.urlparse(self.path)
        action = urllib.parse.parse_qs(url.query).get("a", [""])[0]
        if url.path == "/k" and (action == "ping" or action in TOUCHES):
            if action == "ping":
                print("  Téléphone connecté :", self.client_address[0])
            else:
                appuyer(*TOUCHES[action])
                print("  >", NOMS[action])
            code, texte = 200, b"ok"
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
    serveur = Serveur(("0.0.0.0", PORT), Gestionnaire)
    print("=" * 52)
    print("  TÉLÉCOMMANDE DU COURS : PRÊTE")
    print("=" * 52)
    print("  Adresse(s) de ce PC :", ", ".join(adresses_locales()) or "inconnue")
    print("  Sur le téléphone : Télécommande > Wi-Fi > Chercher le PC")
    print("  Cliquez une fois dans la page du cours, puis laissez")
    print("  cette fenêtre ouverte pendant toute la séance.")
    print("-" * 52)
    serveur.serve_forever()


if __name__ == "__main__":
    main()
