package com.clandestinegamer.hanip;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 한입 Korean — a thin native shell around the web app.
 *
 * The web app is served from a private https origin (app.hanip.local) so its saved
 * progress (localStorage) stays put across updates. Files come from whichever copy is
 * newer: the one bundled in the APK, or a hot fix downloaded from GitHub.
 */
public class MainActivity extends Activity {
    /** Bump only when this Java shell changes in a way web content depends on. */
    static final int SHELL_VERSION = 1;
    static final String HOST = "app.hanip.local";
    static final String START_URL = "https://" + HOST + "/index.html";
    static final String UPDATE_BASE =
            "https://raw.githubusercontent.com/clandestinegamer/hanip-korean/main/web/";
    static final long CHECK_INTERVAL_MS = 30 * 60 * 1000L;

    private WebView web;
    private TextToSpeech tts;
    private volatile String ttsState = "loading";
    private File hotDir;
    private volatile boolean useHot = false;
    private volatile boolean checking = false;
    private long lastCheck = 0;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        hotDir = new File(getFilesDir(), "web");
        useHot = hotVersion() > bundledVersion();

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        web.setWebViewClient(new Client());
        web.addJavascriptInterface(new Bridge(), "Android");
        setContentView(web);
        if (saved != null) web.restoreState(saved);
        else web.loadUrl(START_URL);

        tts = new TextToSpeech(this, status -> {
            if (status != TextToSpeech.SUCCESS) { ttsState = "missing"; return; }
            int r = tts.setLanguage(Locale.KOREAN);
            ttsState = (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED)
                    ? "missing" : "ready";
        });
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { js("window.hanipTts&&hanipTts('start'," + JSONObject.quote(id) + ")"); }
            @Override public void onDone(String id) { js("window.hanipTts&&hanipTts('done'," + JSONObject.quote(id) + ")"); }
            @Override public void onError(String id) { js("window.hanipTts&&hanipTts('error'," + JSONObject.quote(id) + ")"); }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (System.currentTimeMillis() - lastCheck > CHECK_INTERVAL_MS) checkForUpdate();
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.hanipBack?String(hanipBack()):'false'", v -> {
            if (!"\"true\"".equals(v) && !"true".equals(v)) super.onBackPressed();
        });
    }

    @Override
    protected void onDestroy() {
        if (tts != null) tts.shutdown();
        if (web != null) web.destroy();
        super.onDestroy();
    }

    private void js(String code) {
        ui.post(() -> { if (web != null) web.evaluateJavascript(code, null); });
    }

    // ---------- versions ----------

    private int bundledVersion() {
        try (InputStream in = getAssets().open("version.json")) {
            return new JSONObject(readAll(in)).optInt("version", 0);
        } catch (Exception e) { return 0; }
    }

    private int hotVersion() {
        File f = new File(hotDir, "version.json");
        if (!f.exists() || !new File(hotDir, "index.html").exists()) return 0;
        try (InputStream in = new FileInputStream(f)) {
            JSONObject j = new JSONObject(readAll(in));
            if (j.optInt("minShell", 1) > SHELL_VERSION) return 0;
            return j.optInt("version", 0);
        } catch (Exception e) { return 0; }
    }

    private int currentVersion() { return Math.max(bundledVersion(), hotVersion()); }

    // ---------- hot-fix updater ----------

    private void checkForUpdate() {
        if (checking) return;
        checking = true;
        lastCheck = System.currentTimeMillis();
        new Thread(() -> {
            try {
                String bust = "?t=" + System.currentTimeMillis();
                JSONObject remote = new JSONObject(new String(get(UPDATE_BASE + "version.json" + bust), StandardCharsets.UTF_8));
                int v = remote.optInt("version", 0);
                if (v <= currentVersion() || remote.optInt("minShell", 1) > SHELL_VERSION) return;

                JSONArray files = remote.optJSONArray("files");
                File tmp = new File(getFilesDir(), "web-new");
                deleteTree(tmp);
                if (!tmp.mkdirs()) return;
                write(new File(tmp, "index.html"), get(UPDATE_BASE + "index.html" + bust));
                if (files != null) {
                    for (int i = 0; i < files.length(); i++) {
                        String name = files.getString(i);
                        if (name.contains("..") || name.startsWith("/") || name.equals("index.html")) continue;
                        File out = new File(tmp, name);
                        File parent = out.getParentFile();
                        if (parent != null) parent.mkdirs();
                        write(out, get(UPDATE_BASE + name + bust));
                    }
                }
                write(new File(tmp, "version.json"), remote.toString().getBytes(StandardCharsets.UTF_8));
                deleteTree(hotDir);
                if (!tmp.renameTo(hotDir)) return;
                useHot = true;
                js("window.hanipUpdateReady&&hanipUpdateReady(" + v + ")");
            } catch (Exception ignored) {
                // Offline or GitHub unreachable: keep using what we have.
            } finally {
                checking = false;
            }
        }).start();
    }

    private static byte[] get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) { return readBytes(in); }
        } finally { c.disconnect(); }
    }

    private static void write(File f, byte[] data) throws IOException {
        try (OutputStream o = new FileOutputStream(f)) { o.write(data); }
    }

    private static void deleteTree(File f) {
        if (!f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    private static byte[] readBytes(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toByteArray();
    }

    private static String readAll(InputStream in) throws IOException {
        return new String(readBytes(in), StandardCharsets.UTF_8);
    }

    // ---------- serving the web app ----------

    private class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            if (!HOST.equals(u.getHost())) return null;
            String path = u.getPath();
            if (path == null || path.equals("/") || path.isEmpty()) path = "/index.html";
            path = path.substring(1);
            if (path.contains("..")) return notFound();
            try {
                InputStream in;
                File hot = new File(hotDir, path);
                if (useHot && hot.exists()) in = new FileInputStream(hot);
                else in = getAssets().open(path);
                Map<String, String> h = new HashMap<>();
                h.put("Cache-Control", "no-store");
                return new WebResourceResponse(mime(path), "utf-8", 200, "OK", h, in);
            } catch (IOException e) {
                return notFound();
            }
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            if (HOST.equals(u.getHost())) return false;
            try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
            return true;
        }
    }

    private static WebResourceResponse notFound() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", new HashMap<>(),
                new java.io.ByteArrayInputStream(new byte[0]));
    }

    private static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js")) return "text/javascript";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".mp3")) return "audio/mpeg";
        return "application/octet-stream";
    }

    // ---------- bridge for the web app ----------

    private class Bridge {
        @JavascriptInterface
        public boolean speak(String text, float rate, String id) {
            if (!"ready".equals(ttsState)) { js("window.hanipTtsMissing&&hanipTtsMissing()"); return false; }
            tts.setSpeechRate(rate);
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id);
            return true;
        }

        @JavascriptInterface
        public boolean speakAll(String json, float rate) {
            if (!"ready".equals(ttsState)) {
                js("window.hanipTtsMissing&&hanipTtsMissing()");
                return false;
            }
            try {
                JSONArray a = new JSONArray(json);
                tts.setSpeechRate(rate);
                for (int i = 0; i < a.length(); i++) {
                    tts.speak(a.getString(i), i == 0 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null, "s" + i);
                }
                return true;
            } catch (Exception e) { return false; }
        }

        @JavascriptInterface public void stop() { if (tts != null) tts.stop(); }
        @JavascriptInterface public String ttsStatus() { return ttsState; }
        @JavascriptInterface public int shellVersion() { return SHELL_VERSION; }
        @JavascriptInterface public int contentVersion() { return currentVersion(); }
        @JavascriptInterface public void checkUpdate() { checkForUpdate(); }
        @JavascriptInterface public void reload() { ui.post(() -> web.loadUrl(START_URL)); }

        @JavascriptInterface
        public void openTtsSettings() {
            ui.post(() -> {
                try { startActivity(new Intent("com.android.settings.TTS_SETTINGS")); }
                catch (Exception e) { try { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); } catch (Exception ignored) { } }
            });
        }

        @JavascriptInterface
        public void share(String text) {
            ui.post(() -> {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_SUBJECT, "한입 Korean backup");
                i.putExtra(Intent.EXTRA_TEXT, text);
                startActivity(Intent.createChooser(i, "Save backup code"));
            });
        }
    }
}
