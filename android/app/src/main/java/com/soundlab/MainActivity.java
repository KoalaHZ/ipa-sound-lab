package com.soundlab;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebChromeClient;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.util.Locale;

/**
 * The whole app is the same page that runs in a browser, loaded from assets.
 * Two things are added that a WebView does not give for free: audio may start
 * without a tap, and the example words are spoken aloud. They use the voices
 * bundled in the APK (Piper, US and UK, fully offline); the device's own
 * text-to-speech is only a fallback for builds without the bundled voices.
 */
public class MainActivity extends Activity {

    private WebView web;
    private PiperTts piper;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        piper = new PiperTts(this);
        if (piper.available()) {
            piper.warmUp();
        } else {
            piper = null;
        }
        tts = new TextToSpeech(this, status -> ttsReady = status == TextToSpeech.SUCCESS);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowContentAccess(false);
        s.setBlockNetworkLoads(true);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri dest = req.getUrl();
                if (local(dest.toString())) return false;
                if (req.isForMainFrame() && req.hasGesture() && "https".equals(dest.getScheme())) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, dest)); } catch (Exception ignored) {}
                }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "AndroidTTS");
        web.loadUrl("file:///android_asset/index.html");

        setContentView(web);
    }

    /** The device voice, trying the wanted accent, then the other one, then plain English. */
    private boolean speakWithDevice(String text, float rate, String accent) {
        if (!ttsReady || tts == null) return false;
        Locale first = "us".equals(accent) ? Locale.US : Locale.UK;
        Locale second = "us".equals(accent) ? Locale.UK : Locale.US;
        for (Locale l : new Locale[] { first, second, Locale.ENGLISH }) {
            if (tts.isLanguageAvailable(l) >= TextToSpeech.LANG_AVAILABLE) {
                tts.setLanguage(l);
                tts.setSpeechRate(rate <= 0 ? 0.85f : rate);
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "soundlab");
                return true;
            }
        }
        return false;
    }

    private boolean local(String url) {
        return url != null && url.split("#", 2)[0].equals("file:///android_asset/index.html");
    }

    private static final int SAVE = 7011, OPEN = 7012, LIMIT = 262144;
    private String payload;
    private boolean busy;

    private void finishFile(String text, String error) {
        busy = false;
        payload = null;
        if (web == null || isDestroyed() || !local(web.getUrl())) return;
        web.evaluateJavascript("window.soundFile(" + JSONObject.quote(text) + "," + JSONObject.quote(error) + ")", null);
    }

    @Override protected void onActivityResult(int request, int result, Intent intent) {
        if (request != SAVE && request != OPEN) { super.onActivityResult(request, result, intent); return; }
        Uri uri = intent == null ? null : intent.getData();
        if (!busy || result != RESULT_OK || uri == null || !"content".equals(uri.getScheme())) {
            finishFile("", "Cancelled"); return;
        }
        final String text = payload;
        new Thread(() -> {
            try {
                if (request == SAVE) {
                    if (text == null || text.isEmpty()) throw new IOException();
                    try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                        out.write(text.getBytes(StandardCharsets.UTF_8));
                    }
                    runOnUiThread(() -> finishFile("", ""));
                } else {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        byte[] buf = new byte[4096];
                        for (int n; (n = in.read(buf)) != -1;) {
                            if (bytes.size() + n > LIMIT) throw new IOException();
                            bytes.write(buf, 0, n);
                        }
                    }
                    String raw = bytes.toString("UTF-8");
                    if (raw.isEmpty()) throw new IOException();
                    runOnUiThread(() -> finishFile(raw, ""));
                }
            } catch (Exception ex) { runOnUiThread(() -> finishFile("", "File operation failed")); }
        }).start();
    }

    private class Bridge {
        @JavascriptInterface public void backup(String text) {
            runOnUiThread(() -> {
                if (busy || !local(web.getUrl()) || text == null) return;
                if (text.getBytes(StandardCharsets.UTF_8).length > LIMIT) { finishFile("", "Backup too large"); return; }
                busy = true;
                payload = text;
                boolean save = !text.isEmpty();
                Intent intent = new Intent(save ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
                intent.setType(save ? "application/json" : "*/*");
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                if (save) intent.putExtra(Intent.EXTRA_TITLE, "SoundLab-" + System.currentTimeMillis() + ".json");
                try { startActivityForResult(intent, save ? SAVE : OPEN); }
                catch (Exception e) { finishFile("", "File picker unavailable"); }
            });
        }

        /** Speak a word (British, as the original app did). Returns false if no voice is ready. */
        @JavascriptInterface
        public boolean speak(String text, float rate) {
            return speak(text, rate, "uk");
        }

        /** Speak a word in "us" or British ("gb"/"uk") English. Returns false if no voice is ready. */
        @JavascriptInterface
        public boolean speak(String text, float rate, String accent) {
            String acc = "us".equals(accent) ? "us" : "uk";
            float r = rate <= 0 ? 0.85f : rate;
            if (piper != null) {
                if (tts != null) tts.stop();
                piper.speak(text, r, acc, () -> speakWithDevice(text, r, acc));
                return true;
            }
            return speakWithDevice(text, r, acc);
        }

        /** True when words are spoken by the voices bundled in the app (no network needed). */
        @JavascriptInterface
        public boolean builtIn() {
            return piper != null;
        }

        @JavascriptInterface
        public void stop() {
            if (piper != null) piper.stop();
            if (tts != null) tts.stop();
        }
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (piper != null) piper.stop();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
