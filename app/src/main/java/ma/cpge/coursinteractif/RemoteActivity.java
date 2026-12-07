package ma.cpge.coursinteractif;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.util.concurrent.Executors;

/**
 * Télécommande du cours projeté.
 * Mode Wi-Fi : envoie l'action au programme TelecommandeCours.exe du PC (port 8765).
 * Mode Bluetooth : le téléphone se présente comme un clavier (Android 9+), aucun programme sur le PC.
 */
@SuppressWarnings({"MissingPermission", "deprecation"})
public class RemoteActivity extends Activity {

    private static final int PORT = 8765;
    private static final int PORT_DECOUVERTE = 8766;
    private static final int DEMANDE_BT = 7;

    /** Descripteur HID d'un clavier standard (report ID 1). */
    private static final int[] DESCRIPTEUR = {
        0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, 0x01,
        0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
        0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00,
        0xC0
    };

    private WebView web;
    private SharedPreferences prefs;
    private volatile String mode = "wifi";
    private volatile String ipPc = "";

    private BluetoothAdapter adaptateur;
    private BluetoothHidDevice hid;
    private volatile BluetoothDevice hote;

    @Override
    protected void onCreate(Bundle etat) {
        super.onCreate(etat);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("telecommande", MODE_PRIVATE);
        ipPc = prefs.getString("ip", "");
        mode = prefs.getString("mode", "wifi");

        web = new WebView(this);
        setContentView(web);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Pont(), "Remote");
        web.loadUrl("file:///android_asset/telecommande.html");
    }

    /* ---------- communication avec la page ---------- */

    private void js(String code) {
        runOnUiThread(() -> web.evaluateJavascript(code, null));
    }

    private void statut(String type, String message) {
        js("onStatus(" + JSONObject.quote(type) + "," + JSONObject.quote(message) + ")");
    }

    public class Pont {
        @JavascriptInterface public String ipEnregistree() { return ipPc; }
        @JavascriptInterface public String modeEnregistre() { return mode; }

        @JavascriptInterface public void choisirMode(String m) {
            mode = "bluetooth".equals(m) ? "bluetooth" : "wifi";
            prefs.edit().putString("mode", mode).apply();
        }

        @JavascriptInterface public void connecterWifi(String ip) {
            ipPc = ip == null ? "" : ip.trim();
            prefs.edit().putString("ip", ipPc).apply();
            envoyerWifi("ping");
        }

        @JavascriptInterface public void chercherPc() {
            new Thread(RemoteActivity.this::decouvrirPc).start();
        }

        @JavascriptInterface public void activerBluetooth() {
            runOnUiThread(RemoteActivity.this::initBluetooth);
        }

        @JavascriptInterface public void rendreVisible() {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
                    i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180);
                    startActivity(i);
                } catch (Exception e) {
                    statut("err", "Impossible de rendre le téléphone visible");
                }
            });
        }

        @JavascriptInterface public String appareilsAppaires() {
            JSONArray liste = new JSONArray();
            try {
                if (adaptateur != null) {
                    for (BluetoothDevice d : adaptateur.getBondedDevices()) {
                        JSONObject o = new JSONObject();
                        o.put("nom", d.getName() == null ? d.getAddress() : d.getName());
                        o.put("adresse", d.getAddress());
                        liste.put(o);
                    }
                }
            } catch (Exception ignored) { }
            return liste.toString();
        }

        @JavascriptInterface public void connecterAppareil(String adresse) {
            if (hid == null || adaptateur == null) { statut("err", "Activez d'abord le mode clavier"); return; }
            try {
                hid.connect(adaptateur.getRemoteDevice(adresse));
                statut("info", "Connexion en cours…");
            } catch (Exception e) {
                statut("err", "Connexion impossible");
            }
        }

        @JavascriptInterface public void envoyer(String action) {
            agir(action);
        }
    }

    /* ---------- actions ---------- */

    private void agir(String action) {
        vibrer();
        if ("bluetooth".equals(mode)) {
            envoyerTouche(codeHid(action));
        } else {
            envoyerWifi(action);
        }
    }

    /** Codes HID (positions de touches, identiques en AZERTY pour ces touches). */
    private static int codeHid(String action) {
        switch (action) {
            case "next":   return 0x4E; // Page suivante
            case "prev":   return 0x4B; // Page précédente
            case "reveal": return 0x15; // R
            case "draw":   return 0x05; // B
            case "chrono": return 0x06; // C
            case "full":   return 0x3E; // F5
            case "esc":    return 0x29; // Échap
            default:       return 0;
        }
    }

    private void vibrer() {
        try {
            Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null) return;
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(25);
        } catch (Exception ignored) { }
    }

    /* ---------- Wi-Fi ---------- */

    private void envoyerWifi(String action) {
        final String ip = ipPc;
        if (ip.isEmpty()) { statut("err", "Cherchez d'abord le PC"); return; }
        new Thread(() -> {
            try {
                URL u = new URL("http://" + ip + ":" + PORT + "/k?a=" + action);
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(1500);
                c.setReadTimeout(1500);
                int code = c.getResponseCode();
                c.disconnect();
                if (code == 200) statut("ok", "Connecté au PC (" + ip + ")");
                else statut("err", "Réponse inattendue du PC");
            } catch (Exception e) {
                statut("err", "PC injoignable (" + ip + ")");
            }
        }).start();
    }

    private void decouvrirPc() {
        statut("info", "Recherche du PC…");
        DatagramSocket s = null;
        try {
            s = new DatagramSocket();
            s.setBroadcast(true);
            s.setSoTimeout(2500);
            byte[] m = "COURS?".getBytes("UTF-8");
            s.send(new DatagramPacket(m, m.length, InetAddress.getByName("255.255.255.255"), PORT_DECOUVERTE));
            byte[] tampon = new byte[256];
            DatagramPacket p = new DatagramPacket(tampon, tampon.length);
            s.receive(p);
            String r = new String(p.getData(), 0, p.getLength(), "UTF-8");
            if (r.startsWith("COURS-PC")) {
                ipPc = p.getAddress().getHostAddress();
                prefs.edit().putString("ip", ipPc).apply();
                js("onFound(" + JSONObject.quote(ipPc) + "," + JSONObject.quote(r.substring(8).trim()) + ")");
                statut("ok", "PC trouvé : " + ipPc);
            }
        } catch (SocketTimeoutException e) {
            statut("err", "Aucun PC trouvé : TelecommandeCours.exe est-il ouvert, sur le même Wi-Fi ?");
        } catch (Exception e) {
            statut("err", "Recherche impossible : vérifiez le Wi-Fi");
        } finally {
            if (s != null) s.close();
        }
    }

    /* ---------- Bluetooth (clavier) ---------- */

    private void initBluetooth() {
        if (Build.VERSION.SDK_INT < 28) {
            statut("err", "Le mode clavier Bluetooth demande Android 9. Utilisez le Wi-Fi.");
            return;
        }
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_SCAN}, DEMANDE_BT);
            return;
        }
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        adaptateur = bm == null ? null : bm.getAdapter();
        if (adaptateur == null) { statut("err", "Pas de Bluetooth sur ce téléphone"); return; }
        if (!adaptateur.isEnabled()) {
            statut("err", "Activez le Bluetooth, puis réessayez");
            try { startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); } catch (Exception ignored) { }
            return;
        }
        if (hid != null) { statut("info", "Mode clavier déjà actif"); js("onBtReady()"); return; }
        boolean ok = adaptateur.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int profil, BluetoothProfile proxy) {
                hid = (BluetoothHidDevice) proxy;
                enregistrerClavier();
            }
            @Override public void onServiceDisconnected(int profil) {
                hid = null;
            }
        }, BluetoothProfile.HID_DEVICE);
        if (!ok) statut("err", "Ce téléphone ne permet pas le mode clavier. Utilisez le Wi-Fi.");
    }

    private void enregistrerClavier() {
        byte[] desc = new byte[DESCRIPTEUR.length];
        for (int i = 0; i < desc.length; i++) desc[i] = (byte) DESCRIPTEUR[i];
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                "Telecommande cours", "Telecommande du cours interactif", "CPGE",
                BluetoothHidDevice.SUBCLASS1_KEYBOARD, desc);
        try {
            boolean ok = hid.registerApp(sdp, null, null, Executors.newSingleThreadExecutor(), new BluetoothHidDevice.Callback() {
                @Override public void onAppStatusChanged(BluetoothDevice appareil, boolean enregistre) {
                    if (enregistre) {
                        statut("info", "Mode clavier prêt : connectez le PC");
                        js("onBtReady()");
                    } else {
                        statut("err", "Mode clavier arrêté");
                    }
                }
                @Override public void onConnectionStateChanged(BluetoothDevice appareil, int etat) {
                    if (etat == BluetoothProfile.STATE_CONNECTED) {
                        hote = appareil;
                        String nom = appareil.getName() == null ? appareil.getAddress() : appareil.getName();
                        statut("ok", "Connecté en Bluetooth à " + nom);
                    } else if (etat == BluetoothProfile.STATE_DISCONNECTED) {
                        if (appareil.equals(hote)) hote = null;
                        statut("err", "Bluetooth déconnecté");
                    }
                }
            });
            if (!ok) statut("err", "Ce téléphone refuse le mode clavier. Utilisez le Wi-Fi.");
        } catch (Exception e) {
            statut("err", "Ce téléphone refuse le mode clavier. Utilisez le Wi-Fi.");
        }
    }

    private void envoyerTouche(int code) {
        BluetoothDevice h = hote;
        if (hid == null || h == null) { statut("err", "Pas connecté en Bluetooth"); return; }
        if (code == 0) return;
        try {
            hid.sendReport(h, 1, new byte[]{0, 0, (byte) code, 0, 0, 0, 0, 0});
            hid.sendReport(h, 1, new byte[8]);
        } catch (Exception e) {
            statut("err", "Envoi impossible");
        }
    }

    @Override
    public void onRequestPermissionsResult(int requete, String[] permissions, int[] resultats) {
        super.onRequestPermissionsResult(requete, permissions, resultats);
        if (requete == DEMANDE_BT) {
            if (resultats.length > 0 && resultats[0] == PackageManager.PERMISSION_GRANTED) initBluetooth();
            else statut("err", "Autorisation Bluetooth refusée");
        }
    }

    /* Touches de volume : − = suivant, + = retour */
    @Override
    public boolean onKeyDown(int touche, KeyEvent e) {
        if (touche == KeyEvent.KEYCODE_VOLUME_DOWN) { agir("next"); return true; }
        if (touche == KeyEvent.KEYCODE_VOLUME_UP) { agir("prev"); return true; }
        return super.onKeyDown(touche, e);
    }

    @Override
    protected void onDestroy() {
        try {
            if (hid != null) {
                hid.unregisterApp();
                if (adaptateur != null) adaptateur.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
            }
        } catch (Exception ignored) { }
        super.onDestroy();
    }
}
