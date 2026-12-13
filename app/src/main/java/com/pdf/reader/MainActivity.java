package com.pdf.reader;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {
    private static final String HOST = "appassets.local";
    private static final String PDF_PATH = "/__pdf__.pdf";
    private static final String CSP =
        "default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; " +
        "style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; " +
        "font-src 'self' data:; worker-src 'self' blob:; " +
        "connect-src 'self' data: blob:; object-src 'none'; " +
        "frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

    private WebView web;
    private Uri pdfUri;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Uri u = getIntent().getData();
        if (u == null || !"content".equals(u.getScheme())) {
            Toast.makeText(this, "Open a PDF using \"Open with\"", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        pdfUri = u;

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);          // required by PDF.js
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setBlockNetworkLoads(true);
        s.setBlockNetworkImage(true);
        s.setGeolocationEnabled(false);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setBuiltInZoomControls(false);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return handle(r.getUrl());
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true; // never navigate away
            }
        });

        web.loadUrl("https://" + HOST + "/web/viewer.html?file=%2F__pdf__.pdf");
    }

    private WebResourceResponse handle(Uri uri) {
        try {
            if (!"https".equals(uri.getScheme()) || !HOST.equals(uri.getHost())) return blocked();
            String path = uri.getPath();
            if (path == null || path.contains("..")) return blocked();

            if (PDF_PATH.equals(path)) {
                InputStream in = getContentResolver().openInputStream(pdfUri);
                return respond("application/pdf", in);
            }
            InputStream in = getAssets().open("pdfjs" + path);
            return respond(mime(path), in);
        } catch (Exception e) {
            return blocked();
        }
    }

    private WebResourceResponse respond(String mime, InputStream in) {
        Map<String, String> h = new HashMap<>();
        h.put("Content-Security-Policy", CSP);
        h.put("X-Content-Type-Options", "nosniff");
        h.put("Cache-Control", "no-store");
        return new WebResourceResponse(mime, "utf-8", 200, "OK", h, in);
    }

    private WebResourceResponse blocked() {
        return new WebResourceResponse("text/plain", "utf-8", 403, "Blocked",
                new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
    }

    private static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js") || p.endsWith(".mjs")) return "text/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".wasm")) return "application/wasm";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".gif")) return "image/gif";
        if (p.endsWith(".ftl") || p.endsWith(".properties")) return "text/plain";
        return "application/octet-stream";
    }

    @Override
    protected void onDestroy() {
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
