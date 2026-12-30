package com.muzikiwangu.app;

import android.Manifest;
import android.app.Activity;
import android.content.ContentUris;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {
    private static final String HOST = "app.local";
    private static final int ASK = 1;
    private static final int PICK = 2;
    private ValueCallback<Uri[]> picked;
    private WebView web;

    private static String permission() {
        return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(0xFF171233);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return serve(r);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri url = r.getUrl();
                if (HOST.equals(url.getHost())) return false;
                if ("https".equals(url.getScheme()) && "wa.me".equals(url.getHost())) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, url));
                    } catch (RuntimeException ignored) {
                        // Hakuna app ya kufungua link hii
                    }
                }
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (picked != null) picked.onReceiveValue(null);
                picked = callback;
                try {
                    startActivityForResult(params.createIntent(), PICK);
                } catch (RuntimeException e) {
                    picked = null;
                    return false;
                }
                return true;
            }
        });
        setContentView(web);
        web.loadUrl("https://" + HOST + "/index.html");
    }

    /** Ukurasa unatoka ndani ya app, na nyimbo zinatoka kwenye simu. */
    private WebResourceResponse serve(WebResourceRequest request) {
        Uri url = request.getUrl();
        if (!HOST.equals(url.getHost())) return null;
        try {
            String path = url.getPath();
            if ("/index.html".equals(path)) {
                return new WebResourceResponse("text/html", "utf-8", getAssets().open("index.html"));
            }
            if (path != null && path.startsWith("/song/")) {
                return song(Long.parseLong(path.substring(6)), header(request, "Range"));
            }
        } catch (Exception e) {
            return missing();
        }
        return missing();
    }

    private static String header(WebResourceRequest r, String name) {
        for (Map.Entry<String, String> e : r.getRequestHeaders().entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) return e.getValue();
        }
        return null;
    }

    private static WebResourceResponse missing() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
    }

    private WebResourceResponse song(long id, String range) throws IOException {
        Uri uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
        ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(uri, "r");
        if (fd == null) return missing();
        long size = fd.getStatSize();
        long start = 0, end = size - 1;
        if (range != null && range.startsWith("bytes=")) {
            String[] p = range.substring(6).split("-", -1);
            if (!p[0].isEmpty()) start = Long.parseLong(p[0]);
            if (p.length > 1 && !p[1].isEmpty()) end = Math.min(end, Long.parseLong(p[1]));
        }
        FileInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd);
        in.getChannel().position(start);
        String type = getContentResolver().getType(uri);
        Map<String, String> h = new HashMap<>();
        h.put("Accept-Ranges", "bytes");
        h.put("Content-Length", String.valueOf(end - start + 1));
        if (range != null) h.put("Content-Range", "bytes " + start + "-" + end + "/" + size);
        return new WebResourceResponse(type == null ? "audio/mpeg" : type, null,
                range != null ? 206 : 200, range != null ? "Partial Content" : "OK",
                h, limit(in, end - start + 1));
    }

    private static InputStream limit(InputStream in, final long length) {
        return new FilterInputStream(in) {
            private long left = length;

            @Override
            public int read() throws IOException {
                if (left <= 0) return -1;
                int b = super.read();
                if (b >= 0) left--;
                return b;
            }

            @Override
            public int read(byte[] buf, int off, int len) throws IOException {
                if (left <= 0) return -1;
                int n = super.read(buf, off, (int) Math.min(len, left));
                if (n > 0) left -= n;
                return n;
            }
        };
    }

    private void sendSongs() {
        new Thread(() -> {
            JSONArray list = new JSONArray();
            String[] columns = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE};
            try (Cursor c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    columns, MediaStore.Audio.Media.IS_MUSIC + " != 0", null,
                    MediaStore.Audio.Media.TITLE + " COLLATE NOCASE")) {
                while (c != null && c.moveToNext()) {
                    JSONObject song = new JSONObject();
                    song.put("id", c.getLong(0));
                    song.put("name", String.valueOf(c.getString(1)));
                    list.put(song);
                }
            } catch (Exception ignored) {
                // Orodha inabaki na zilizopatikana tayari
            }
            run("window.onScan(" + list + ")");
        }).start();
    }

    private void run(String js) {
        runOnUiThread(() -> web.evaluateJavascript(js, null));
    }

    private boolean allowed() {
        return checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        if (code != ASK) return;
        if (allowed()) sendSongs();
        else run("window.onScanDenied()");
    }

    private class Bridge {
        @JavascriptInterface
        public void ready() {
            if (allowed()) sendSongs();
        }

        @JavascriptInterface
        public void scan() {
            runOnUiThread(() -> {
                if (allowed()) {
                    sendSongs();
                } else if (Build.VERSION.SDK_INT >= 33) {
                    requestPermissions(new String[]{permission(), Manifest.permission.POST_NOTIFICATIONS}, ASK);
                } else {
                    requestPermissions(new String[]{permission()}, ASK);
                }
            });
        }

        @JavascriptInterface
        public void playing(boolean on, String title) {
            runOnUiThread(() -> {
                Intent i = new Intent(MainActivity.this, PlayService.class).putExtra("title", title);
                try {
                    if (on) startForegroundService(i);
                    else stopService(i);
                } catch (RuntimeException ignored) {
                    // Android inaweza kukataa kuanzisha huduma app ikiwa nyuma
                }
            });
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code != PICK || picked == null) return;
        picked.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
        picked = null;
    }

    @Override
    public void onBackPressed() {
        moveTaskToBack(true);
    }

    @Override
    protected void onDestroy() {
        stopService(new Intent(this, PlayService.class));
        web.destroy();
        super.onDestroy();
    }
}
