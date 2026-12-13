package bw.gov.yedp;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.security.cert.X509Certificate;
import java.util.Collections;

import javax.net.ssl.HttpsURLConnection;

/**
 * YEDP app: a full-screen shell around the YEDP portal that finds the server by itself.
 * 1. Tries the last server it used.  2. If that fails (new network, new IP) it searches the phone's Wi-Fi.
 * 3. If still not found, you can type the address once (an IP or a domain name).
 */
public class MainActivity extends Activity {
    private static final String PREFS = "yedp", K_URL = "url", DEFAULT_PATH = "/YEDF/";
    private static final int REQ_FILE = 11, REQ_CAM_FILE = 12, REQ_CAM_WEB = 13;
    private static final int SKY = 0xFF64C6ED, NAVY = 0xFF0A2342;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private WebView web;
    private LinearLayout splash;
    private TextView status;
    private ProgressBar bar;
    private Button retry, change;

    private String base;                 // e.g. https://192.168.0.137
    private String path = DEFAULT_PATH;  // folder of the portal on the server
    private boolean scanAllowed = true;  // search the network only when the saved address is an IP
    private boolean searching = false, failed = false, clearHistory = false;
    private long lastLost = 0;

    private ValueCallback<Uri[]> fileCb;
    private WebChromeClient.FileChooserParams pendingParams;
    private Uri cameraUri;
    private PermissionRequest pendingWebPerm;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(SKY);
        getWindow().setNavigationBarColor(Color.WHITE);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        FrameLayout root = new FrameLayout(this);
        web = new WebView(this);
        setupWeb();
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        buildSplash();
        root.addView(splash, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        loadSaved();
        startSearch();
    }

    /* ───────────────────────────── finding the server ───────────────────────────── */

    private void loadSaved() {
        String u = getSharedPreferences(PREFS, MODE_PRIVATE).getString(K_URL, null);
        if (u == null) return;
        try { parse(u); } catch (Exception e) { base = null; }
    }

    private void parse(String s) throws MalformedURLException {
        URL u = new URL(s);
        if (!"https".equals(u.getProtocol())) throw new MalformedURLException("Use https");
        boolean ip = u.getHost().matches("^\\d{1,3}(\\.\\d{1,3}){3}$");
        String p = u.getPath();
        if (p == null || p.isEmpty() || p.equals("/")) p = ip ? DEFAULT_PATH : "/";
        if (!p.endsWith("/")) p += "/";
        base = "https://" + u.getAuthority();
        path = p;
        scanAllowed = ip;
    }

    private void startSearch() {
        if (searching) return;
        searching = true;
        showSplash("Looking for the YEDP server…", true);
        final String b = base, p = path;
        final boolean scan = scanAllowed;
        new Thread(() -> {
            final String found = Finder.find(this, b, p, scan, s -> ui.post(() -> status.setText(s)));
            ui.post(() -> {
                searching = false;
                if (found != null) open(found); else notFound();
            });
        }).start();
    }

    private void open(String found) {
        base = found;
        failed = false;
        clearHistory = true;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(K_URL, base + path).apply();
        status.setText("Opening YEDP…");
        web.loadUrl(base + path);
    }

    private void notFound() {
        showSplash("Could not find the YEDP server.\n\nCheck that this phone is on the same Wi-Fi as the computer and that WampServer is running.", false);
    }

    private void lostServer() {
        long now = System.currentTimeMillis();
        boolean loop = now - lastLost < 8000;
        lastLost = now;
        failed = true;
        web.stopLoading();
        web.loadUrl("about:blank");
        if (loop) { if (!searching) notFound(); return; }
        startSearch();   // the IP may have changed: look again
    }

    private void askAddress() {
        final EditText et = new EditText(this);
        et.setSingleLine();
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        et.setHint("192.168.0.137  or  yedp.example.com/YEDF/");
        if (base != null) et.setText(base.substring(8) + path);
        new AlertDialog.Builder(this)
                .setTitle("Server address")
                .setMessage("Leave empty to search the network automatically.")
                .setView(et)
                .setPositiveButton("Save", (d, w) -> applyAddress(et.getText().toString().trim()))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void applyAddress(String s) {
        if (s.isEmpty()) {
            base = null; path = DEFAULT_PATH; scanAllowed = true;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(K_URL).apply();
        } else {
            try {
                if (!s.contains("://")) s = "https://" + s;
                parse(s);
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(K_URL, base + path).apply();
            } catch (Exception e) {
                Toast.makeText(this, "That address is not valid. Use https.", Toast.LENGTH_LONG).show();
                return;
            }
        }
        startSearch();
    }

    /* ───────────────────────────── screens ───────────────────────────── */

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void buildSplash() {
        splash = new LinearLayout(this);
        splash.setOrientation(LinearLayout.VERTICAL);
        splash.setGravity(Gravity.CENTER);
        splash.setBackgroundColor(SKY);
        splash.setPadding(dp(32), dp(32), dp(32), dp(32));
        splash.setClickable(true);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        splash.addView(logo, new LinearLayout.LayoutParams(dp(96), dp(96)));

        TextView title = new TextView(this);
        title.setText("YEDP");
        title.setTextColor(NAVY);
        title.setTextSize(28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, dp(12), 0, dp(4));
        splash.addView(title);

        status = new TextView(this);
        status.setTextColor(NAVY);
        status.setTextSize(16);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(8), 0, dp(16));
        splash.addView(status);

        bar = new ProgressBar(this);
        bar.getIndeterminateDrawable().setTint(NAVY);
        splash.addView(bar, new LinearLayout.LayoutParams(dp(40), dp(40)));

        retry = new Button(this);
        retry.setText("Try again");
        retry.setAllCaps(false);
        retry.setOnClickListener(v -> startSearch());
        splash.addView(retry, new LinearLayout.LayoutParams(-1, -2));

        change = new Button(this);
        change.setText("Enter server address");
        change.setAllCaps(false);
        change.setOnClickListener(v -> askAddress());
        splash.addView(change, new LinearLayout.LayoutParams(-1, -2));
    }

    private void showSplash(String msg, boolean busy) {
        status.setText(msg);
        bar.setVisibility(busy ? View.VISIBLE : View.GONE);
        retry.setVisibility(busy ? View.GONE : View.VISIBLE);
        change.setVisibility(busy ? View.GONE : View.VISIBLE);
        splash.setVisibility(View.VISIBLE);
    }

    private boolean sameServer(Uri u) {
        if (u == null || base == null || u.getHost() == null) return false;
        return u.getHost().equalsIgnoreCase(Uri.parse(base).getHost());
    }

    /* ───────────────────────────── the web view ───────────────────────────── */

    private void setupWeb() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setUserAgentString(s.getUserAgentString() + " YEDPApp/1.0");
        web.setBackgroundColor(0xFFEAF5F8);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, false);
        web.addJavascriptInterface(new Bridge(), "YEDPApp");

        // Tell the portal it is running as an installed app BEFORE its own scripts start,
        // so it never shows "Install app" buttons or pop-ups.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web,
                    "try{Object.defineProperty(navigator,'standalone',{get:function(){return true},configurable:true});}catch(e){}",
                    Collections.singleton("https://*"));
        }

        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String sch = u.getScheme() == null ? "" : u.getScheme();
                if ("https".equals(sch) && sameServer(u)) return false;
                if (sch.equals("blob") || sch.equals("about") || sch.equals("data") || sch.equals("javascript")) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (ActivityNotFoundException ignored) { }
                return true;
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (failed || "about:blank".equals(url)) return;
                if (clearHistory) { v.clearHistory(); clearHistory = false; }
                // safety net: hide any install button or pop-up the page may still create
                v.evaluateJavascript("(function(){try{var s=document.createElement('style');"
                        + "s.textContent='.inst-btn,#in-ov,.app-install{display:none!important}';"
                        + "document.head.appendChild(s);document.body.classList.add('is-app');}catch(e){}})()", null);
                splash.setVisibility(View.GONE);
            }
            @Override public void onReceivedSslError(WebView v, SslErrorHandler h, SslError e) {
                try {
                    X509Certificate c = e.getCertificate().getX509Certificate();
                    if (Pins.matches(MainActivity.this, c) && sameServer(Uri.parse(e.getUrl()))) { h.proceed(); return; }
                } catch (Exception ignored) { }
                h.cancel();
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) lostServer();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                pendingParams = p;
                if (wantsImage(p) && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM_FILE);
                } else {
                    launchChooser(p, wantsImage(p));
                }
                return true;
            }
            @Override public void onPermissionRequest(final PermissionRequest r) {
                runOnUiThread(() -> handleWebPermission(r));
            }
        });

        web.setDownloadListener((url, ua, cd, mime, len) -> {
            if (!url.startsWith("https://")) return;   // blob: downloads go through YEDPApp.save() (see server-patches)
            final String cookie = CookieManager.getInstance().getCookie(url);
            new Thread(() -> {
                HttpsURLConnection h = null;
                try {
                    h = Pins.open(this, url, 8000, 60000);
                    if (cookie != null) h.setRequestProperty("Cookie", cookie);
                    h.setRequestProperty("User-Agent", ua);
                    if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
                    String type = h.getContentType();
                    String name = clean(URLUtil.guessFileName(url, h.getHeaderField("Content-Disposition"), type));
                    saveStream(name, type != null ? type.split(";")[0] : mime, h.getInputStream());
                    toast("Saved to Downloads/YEDP: " + name);
                } catch (Exception e) {
                    toast("Download failed");
                } finally {
                    if (h != null) h.disconnect();
                }
            }).start();
        });
    }

    /* ───────────────────────────── camera and files ───────────────────────────── */

    private boolean wantsImage(WebChromeClient.FileChooserParams p) {
        if (p.isCaptureEnabled()) return true;
        String[] t = p.getAcceptTypes();
        if (t == null || t.length == 0) return true;
        for (String x : t) if (x == null || x.isEmpty() || x.startsWith("image") || x.equals("*/*")) return true;
        return false;
    }

    private void launchChooser(WebChromeClient.FileChooserParams p, boolean allowCamera) {
        Intent cam = null;
        cameraUri = null;
        if (allowCamera && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            try {
                File dir = new File(getCacheDir(), "captures");
                dir.mkdirs();
                File f = File.createTempFile("cap_", ".jpg", dir);
                cameraUri = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
                cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                cam.putExtra(MediaStore.EXTRA_OUTPUT, cameraUri);
                cam.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception e) {
                cam = null;
                cameraUri = null;
            }
        }
        Intent go;
        if (p.isCaptureEnabled() && cam != null) {
            go = cam;                                   // the page asked for the camera directly
        } else {
            go = new Intent(Intent.ACTION_CHOOSER);
            go.putExtra(Intent.EXTRA_INTENT, p.createIntent());
            go.putExtra(Intent.EXTRA_TITLE, "Choose a file");
            if (cam != null) go.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{cam});
        }
        try {
            startActivityForResult(go, REQ_FILE);
        } catch (Exception e) {
            if (fileCb != null) fileCb.onReceiveValue(null);
            fileCb = null;
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_FILE || fileCb == null) return;
        Uri[] out = null;
        if (res == RESULT_OK) {
            if (data != null && (data.getData() != null || data.getClipData() != null)) {
                out = WebChromeClient.FileChooserParams.parseResult(res, data);
            } else if (cameraUri != null) {
                out = new Uri[]{cameraUri};             // the camera saved the photo in our own file
            }
        }
        fileCb.onReceiveValue(out);
        fileCb = null;
        cameraUri = null;
    }

    private void handleWebPermission(PermissionRequest r) {
        boolean cam = false;
        for (String x : r.getResources()) if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(x)) cam = true;
        if (!cam || !sameServer(r.getOrigin())) { r.deny(); return; }
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            r.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
        } else {
            pendingWebPerm = r;
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM_WEB);
        }
    }

    @Override public void onRequestPermissionsResult(int rc, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(rc, perms, grants);
        boolean ok = grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED;
        if (rc == REQ_CAM_FILE) {
            if (fileCb != null && pendingParams != null) launchChooser(pendingParams, ok);
        } else if (rc == REQ_CAM_WEB && pendingWebPerm != null) {
            if (ok) pendingWebPerm.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE}); else pendingWebPerm.deny();
            pendingWebPerm = null;
        }
    }

    /* ───────────────────────────── saving downloads ───────────────────────────── */

    private static String clean(String name) {
        String n = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return n.isEmpty() ? "download" : n;
    }

    private void toast(final String m) { runOnUiThread(() -> Toast.makeText(this, m, Toast.LENGTH_LONG).show()); }

    private void saveStream(String name, String mime, InputStream in) throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, name);
        v.put(MediaStore.Downloads.MIME_TYPE, mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/YEDP");
        v.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (u == null) throw new IOException("Cannot create file");
        try (OutputStream o = getContentResolver().openOutputStream(u); InputStream i = in) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = i.read(buf)) > 0) o.write(buf, 0, n);
        }
        v.clear();
        v.put(MediaStore.Downloads.IS_PENDING, 0);
        getContentResolver().update(u, v, null, null);
    }

    /** Lets the portal's protected-download script hand a finished file to the phone. */
    private class Bridge {
        @JavascriptInterface public void save(final String name, final String mime, final String base64) {
            new Thread(() -> {
                try {
                    String n = clean(name);
                    saveStream(n, mime, new ByteArrayInputStream(Base64.decode(base64, Base64.DEFAULT)));
                    toast("Saved to Downloads/YEDP: " + n);
                } catch (Exception e) {
                    toast("Could not save the file");
                }
            }).start();
        }
    }

    /* ───────────────────────────── back button, lifecycle ───────────────────────────── */

    @Override public void onBackPressed() {
        if (splash.getVisibility() == View.VISIBLE || !web.canGoBack()) { confirmExit(); return; }
        web.goBack();
    }

    private void confirmExit() {
        new AlertDialog.Builder(this)
                .setTitle("YEDP")
                .setMessage("What would you like to do?")
                .setPositiveButton("Exit", (d, w) -> finish())
                .setNeutralButton("Change server", (d, w) -> askAddress())
                .setNegativeButton("Stay", null)
                .show();
    }

    @Override protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }

    @Override protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
