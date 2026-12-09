package com.soundlab;

import android.app.Activity;
import android.os.Bundle;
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
        web.setWebViewClient(new WebViewClient());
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

    private class Bridge {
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
