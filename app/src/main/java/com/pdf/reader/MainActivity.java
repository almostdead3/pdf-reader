package com.pdf.reader;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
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
    private static final String JS_COUNT =
        "(function(){var c=document.getElementById('findResultsCount')," +
        "m=document.getElementById('findMsg');" +
        "return ((c&&c.textContent)||'')+' '+((m&&m.textContent)||'');})()";

    private static final int UI_STABLE = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
    private static final int UI_HIDDEN = UI_STABLE
            | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;

    private WebView web;
    private Uri pdfUri;
    private String title = "PDF";

    private FrameLayout toolbar;
    private LinearLayout normalBar, searchBar;
    private EditText input;
    private TextView count;
    private boolean barsShown = true, searching = false;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable readCount = new Runnable() {
        @Override public void run() {
            if (web == null) return;
            web.evaluateJavascript(JS_COUNT, new ValueCallback<String>() {
                @Override public void onReceiveValue(String v) {
                    if (v == null || "null".equals(v)) { count.setText(""); return; }
                    count.setText(v.replaceAll("^\"|\"$", "").trim());
                }
            });
        }
    };

    // ---------- simple drawn icons (no image files needed) ----------
    private static class Icon extends View {
        static final int BACK = 0, SEARCH = 1, MORE = 2, CLOSE = 3, UP = 4, DOWN = 5;
        private final int type;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float u;

        Icon(Context c, int type) {
            super(c);
            this.type = type;
            u = c.getResources().getDisplayMetrics().density;
            p.setColor(Color.WHITE);
            p.setStrokeWidth(2 * u);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            Path path = new Path();
            p.setStyle(Paint.Style.STROKE);
            switch (type) {
                case BACK:
                    path.moveTo(cx + 9 * u, cy); path.lineTo(cx - 9 * u, cy);
                    path.moveTo(cx - 2 * u, cy - 7 * u); path.lineTo(cx - 9 * u, cy);
                    path.lineTo(cx - 2 * u, cy + 7 * u);
                    c.drawPath(path, p);
                    break;
                case SEARCH:
                    c.drawCircle(cx - 2 * u, cy - 2 * u, 7 * u, p);
                    c.drawLine(cx + 3 * u, cy + 3 * u, cx + 9 * u, cy + 9 * u, p);
                    break;
                case MORE:
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(cx, cy - 7 * u, 2 * u, p);
                    c.drawCircle(cx, cy, 2 * u, p);
                    c.drawCircle(cx, cy + 7 * u, 2 * u, p);
                    break;
                case CLOSE:
                    c.drawLine(cx - 7 * u, cy - 7 * u, cx + 7 * u, cy + 7 * u, p);
                    c.drawLine(cx - 7 * u, cy + 7 * u, cx + 7 * u, cy - 7 * u, p);
                    break;
                case UP:
                    path.moveTo(cx - 7 * u, cy + 3 * u); path.lineTo(cx, cy - 4 * u);
                    path.lineTo(cx + 7 * u, cy + 3 * u);
                    c.drawPath(path, p);
                    break;
                default:
                    path.moveTo(cx - 7 * u, cy - 3 * u); path.lineTo(cx, cy + 4 * u);
                    path.lineTo(cx + 7 * u, cy - 3 * u);
                    c.drawPath(path, p);
                    break;
            }
        }
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private Icon icon(int type, String desc, View.OnClickListener l) {
        Icon i = new Icon(this, type);
        TypedValue tv = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) {
            i.setBackgroundResource(tv.resourceId);
        }
        i.setContentDescription(desc);
        i.setOnClickListener(l);
        i.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(64)));
        return i;
    }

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
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && n.length() > 0) title = n;
            }
        } catch (Exception ignored) { }

        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        getWindow().getDecorView().setSystemUiVisibility(UI_STABLE);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        // fixed padding = normal status/nav bar size, so the PDF never jumps when bars hide
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                v.setPadding(0, in.getStableInsetTop(), 0, in.getStableInsetBottom());
                return in;
            }
        });
        setContentView(root);

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // see-through header over the PDF
        toolbar = new FrameLayout(this);
        toolbar.setBackgroundColor(Color.argb(215, 48, 48, 48));
        root.addView(toolbar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64), Gravity.TOP));

        buildNormalBar();
        buildSearchBar();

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

        // tap anywhere on the PDF to hide / show the bars
        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                toggleBars();
                return false;
            }
        });
        web.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                gd.onTouchEvent(e);
                return false;
            }
        });

        web.loadUrl("https://" + HOST + "/web/viewer.html?file=%2F__pdf__.pdf");
    }

    private void buildNormalBar() {
        normalBar = new LinearLayout(this);
        normalBar.setOrientation(LinearLayout.HORIZONTAL);
        normalBar.setGravity(Gravity.CENTER_VERTICAL);

        Icon back = icon(Icon.BACK, "Back", new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(64)));
        normalBar.addView(back);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        normalBar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        normalBar.addView(icon(Icon.SEARCH, "Search", new View.OnClickListener() {
            @Override public void onClick(View v) { openSearch(); }
        }));

        final Icon more = icon(Icon.MORE, "More options", null);
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                PopupMenu m = new PopupMenu(MainActivity.this, more);
                m.getMenu().add(0, 1, 0, "Share");
                m.getMenu().add(0, 2, 1, "Print");
                m.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
                    @Override public boolean onMenuItemClick(MenuItem item) {
                        if (item.getItemId() == 1) sharePdf(); else printPdf();
                        return true;
                    }
                });
                m.show();
            }
        });
        normalBar.addView(more);

        toolbar.addView(normalBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void buildSearchBar() {
        searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setVisibility(View.GONE);

        Icon back = icon(Icon.BACK, "Close search", new View.OnClickListener() {
            @Override public void onClick(View v) { closeSearch(); }
        });
        back.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(64)));
        searchBar.addView(back);

        input = new EditText(this);
        input.setHint("Search in document");
        input.setHintTextColor(Color.GRAY);
        input.setTextColor(Color.WHITE);
        input.setBackground(null);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
            @Override public void onTextChanged(CharSequence a, int b, int c, int d) { }
            @Override public void afterTextChanged(Editable e) { find(e.toString(), false, false); }
        });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int a, android.view.KeyEvent e) {
                find(input.getText().toString(), true, false);
                hideKeyboard();
                return true;
            }
        });
        searchBar.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        count = new TextView(this);
        count.setTextColor(Color.LTGRAY);
        count.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        count.setSingleLine(true);
        count.setEllipsize(TextUtils.TruncateAt.END);
        count.setMaxWidth(dp(96));
        searchBar.addView(count);

        searchBar.addView(icon(Icon.UP, "Previous match", new View.OnClickListener() {
            @Override public void onClick(View v) { find(input.getText().toString(), true, true); hideKeyboard(); }
        }));
        searchBar.addView(icon(Icon.DOWN, "Next match", new View.OnClickListener() {
            @Override public void onClick(View v) { find(input.getText().toString(), true, false); hideKeyboard(); }
        }));

        toolbar.addView(searchBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ---------- bars ----------
    private void toggleBars() {
        if (searching) { hideKeyboard(); return; }
        barsShown = !barsShown;
        toolbar.setVisibility(barsShown ? View.VISIBLE : View.GONE);
        getWindow().getDecorView().setSystemUiVisibility(barsShown ? UI_STABLE : UI_HIDDEN);
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
    }

    // ---------- search ----------
    private void openSearch() {
        searching = true;
        normalBar.setVisibility(View.GONE);
        searchBar.setVisibility(View.VISIBLE);
        input.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(input, 0);
    }

    private void closeSearch() {
        hideKeyboard();
        input.setText("");
        count.setText("");
        searching = false;
        searchBar.setVisibility(View.GONE);
        normalBar.setVisibility(View.VISIBLE);
    }

    private void find(String q, boolean again, boolean prev) {
        if (web == null) return;
        String js = "(function(){var a=window.PDFViewerApplication;if(!a||!a.eventBus)return;" +
            "a.eventBus.dispatch('find',{source:window,type:" + (again ? "'again'" : "''") +
            ",query:" + JSONObject.quote(q) +
            ",caseSensitive:false,entireWord:false,highlightAll:true,findPrevious:" + prev +
            ",matchDiacritics:false});})()";
        web.evaluateJavascript(js, null);
        handler.removeCallbacks(readCount);
        handler.postDelayed(readCount, 500);
        if (q.length() == 0) count.setText("");
    }

    // ---------- share / print ----------
    private void sharePdf() {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("application/pdf");
        i.putExtra(Intent.EXTRA_STREAM, pdfUri);
        i.setClipData(ClipData.newRawUri("", pdfUri));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, "Share"));
        } catch (Exception e) {
            Toast.makeText(this, "Can't share this file", Toast.LENGTH_SHORT).show();
        }
    }

    private void printPdf() {
        PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
        if (pm == null) return;
        final String name = title;
        pm.print(name, new PrintDocumentAdapter() {
            @Override
            public void onLayout(PrintAttributes o, PrintAttributes n, CancellationSignal cs,
                                 LayoutResultCallback cb, Bundle extras) {
                if (cs.isCanceled()) { cb.onLayoutCancelled(); return; }
                cb.onLayoutFinished(new PrintDocumentInfo.Builder(name)
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                        .build(), true);
            }
            @Override
            public void onWrite(PageRange[] pages, ParcelFileDescriptor dest, CancellationSignal cs,
                                WriteResultCallback cb) {
                try (InputStream in = getContentResolver().openInputStream(pdfUri);
                     OutputStream out = new FileOutputStream(dest.getFileDescriptor())) {
                    byte[] buf = new byte[16384];
                    int r;
                    while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                    cb.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
                } catch (Exception e) {
                    cb.onWriteFailed(String.valueOf(e));
                }
            }
        }, null);
    }

    // ---------- offline asset server ----------
    private WebResourceResponse handle(Uri uri) {
        try {
            if (!"https".equals(uri.getScheme()) || !HOST.equals(uri.getHost())) return blocked();
            String path = uri.getPath();
            if (path == null || path.contains("..")) return blocked();

            if (PDF_PATH.equals(path)) {
                InputStream in = getContentResolver().openInputStream(pdfUri);
                return respond("application/pdf", in);
            }
            if (path.startsWith("/extra/")) {
                return respond(mime(path), getAssets().open("extra/" + path.substring(7)));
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
    public void onBackPressed() {
        if (searching) closeSearch(); else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
