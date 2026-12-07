package ma.cpge.coursinteractif;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Lecteur de cours interactifs HTML : cours intégrés + ouverture de fichiers .html. */
public class MainActivity extends Activity {

    private static final int CHOISIR_FICHIER = 1;
    private static final String ACCUEIL = "file:///android_asset/index.html";
    private WebView web;

    @Override
    protected void onCreate(Bundle etat) {
        super.onCreate(etat);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); // écran allumé pendant le cours

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // effectif, absents, scores
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);

        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Pont(), "Android");

        if (!ouvrirDepuisIntent(getIntent())) {
            web.loadUrl(ACCUEIL);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        ouvrirDepuisIntent(intent);
    }

    private boolean ouvrirDepuisIntent(Intent intent) {
        if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            chargerFichier(intent.getData());
            return true;
        }
        return false;
    }

    /** Lit le fichier choisi et l'affiche ; même origine que les cours intégrés (classe partagée). */
    private void chargerFichier(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] tampon = new byte[8192];
            int n;
            while ((n = in.read(tampon)) > 0) {
                out.write(tampon, 0, n);
            }
            web.loadDataWithBaseURL("file:///android_asset/cours/", out.toString("UTF-8"),
                    "text/html", "UTF-8", ACCUEIL);
        } catch (Exception e) {
            Toast.makeText(this, "Impossible d'ouvrir ce fichier", Toast.LENGTH_LONG).show();
        }
    }

    /** Fonctions appelables depuis la page d'accueil (window.Android). */
    public class Pont {
        @JavascriptInterface
        public void ouvrirTelecommande() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, RemoteActivity.class)));
        }

        @JavascriptInterface
        public void ouvrirFichier() {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(i, CHOISIR_FICHIER);
            });
        }
    }

    @Override
    protected void onActivityResult(int requete, int resultat, Intent donnees) {
        super.onActivityResult(requete, resultat, donnees);
        if (requete == CHOISIR_FICHIER && resultat == RESULT_OK && donnees != null && donnees.getData() != null) {
            chargerFichier(donnees.getData());
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
