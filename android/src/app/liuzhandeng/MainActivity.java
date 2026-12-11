package app.liuzhandeng;

import android.app.Activity;
import android.content.res.AssetManager;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Collections;

public final class MainActivity extends Activity {
    private static final String TAG = "Liuzhandeng";
    private static final String ASSET_HOST = "appassets.androidplatform.net";
    private static final String HOME_PATH = "/index.html";
    private static final String HOME_URL = "https://" + ASSET_HOST + HOME_PATH;
    private static final String SCREEN_STATE = "screen";
    private FrameLayout layout;
    private WebView webView;
    private String route = "home";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        layout = new FrameLayout(this);
        layout.setBackgroundColor(getColor(R.color.background));
        if (Build.VERSION.SDK_INT >= 30) {
            layout.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets space = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(space.left, space.top, space.right, space.bottom);
                return insets;
            });
        }

        setContentView(layout);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        layout.requestApplyInsets();
        if (savedInstanceState != null) {
            rememberRoute(savedInstanceState.getString(SCREEN_STATE));
        }
        openPage();
    }

    private void openPage() {
        layout.removeAllViews();
        try {
            webView = new WebView(this);
            webView.setBackgroundColor(getColor(R.color.background));
            webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
            WebSettings settings = webView.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setAllowFileAccess(false);
            settings.setAllowContentAccess(false);
            settings.setMediaPlaybackRequiresUserGesture(true);
            webView.setWebViewClient(new LocalContent(getAssets()));
            layout.addView(webView, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            webView.loadUrl(HOME_URL + "#" + route);
        } catch (RuntimeException | LinkageError failure) {
            Log.e(TAG, "WebView could not start", failure);
            releasePage();
            showRecovery(R.string.webview_unavailable);
        }
    }

    private void rememberRoute(String fragment) {
        route = "company".equals(fragment) || "reminder".equals(fragment) ? fragment : "home";
    }

    private void releasePage() {
        WebView page = webView;
        webView = null;
        if (page != null) {
            layout.removeView(page);
            page.destroy();
        }
    }

    private void showRecovery(int message) {
        int margin = (int) (24 * getResources().getDisplayMetrics().density);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(margin, margin, margin, margin);
        TextView title = new TextView(this);
        title.setTextAppearance(android.R.style.TextAppearance_Material_Headline);
        title.setText(R.string.open_failed);
        panel.addView(title);
        TextView description = new TextView(this);
        description.setTextAppearance(android.R.style.TextAppearance_Material_Body1);
        description.setText(message);
        LinearLayout.LayoutParams details = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        details.topMargin = margin / 2;
        details.bottomMargin = margin / 2;
        panel.addView(description, details);
        Button retry = new Button(this);
        retry.setText(R.string.retry);
        retry.setOnClickListener(view -> openPage());
        panel.addView(retry);
        layout.addView(panel, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL));
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(SCREEN_STATE, route);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
            // The shared page rechecks the reminder against the current wall clock.
            webView.evaluateJavascript("window.dispatchEvent(new Event('focus'))", null);
        }
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            // Reuse the page's cleanup so ambient audio stops in the background.
            webView.evaluateJavascript("window.dispatchEvent(new Event('pagehide'))", null);
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (webView != null && !"home".equals(route)) {
            webView.evaluateJavascript("window.location.hash = 'home'", null);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        releasePage();
        super.onDestroy();
    }

    private final class LocalContent extends WebViewClient {
        private final AssetManager assets;

        LocalContent(AssetManager assets) {
            this.assets = assets;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            return !isLocal(url) || !HOME_PATH.equals(url.getPath());
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
            if (view == webView) {
                rememberRoute(Uri.parse(url).getFragment());
            }
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            if (view == webView) {
                Log.e(TAG, "WebView renderer exited; crashed=" + detail.didCrash());
                releasePage();
                showRecovery(R.string.renderer_stopped);
            }
            return true;
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            String path = url.getPath();
            if (!isLocal(url) || !"GET".equals(request.getMethod()) || path == null) {
                return notFound();
            }
            String mimeType;
            switch (path) {
                case HOME_PATH: mimeType = "text/html"; break;
                case "/style.css": mimeType = "text/css"; break;
                case "/app.js": mimeType = "text/javascript"; break;
                case "/lamp.webp": mimeType = "image/webp"; break;
                default: return notFound();
            }
            try {
                String encoding = "image/webp".equals(mimeType) ? null : "UTF-8";
                return new WebResourceResponse(mimeType, encoding, 200, "OK",
                        Collections.emptyMap(), assets.open("web" + path));
            } catch (IOException unavailable) {
                Log.e(TAG, "Missing bundled page asset " + path, unavailable);
                return notFound();
            }
        }

        private boolean isLocal(Uri url) {
            return "https".equals(url.getScheme()) && ASSET_HOST.equals(url.getAuthority());
        }

        private WebResourceResponse notFound() {
            return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                    Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
        }
    }
}
