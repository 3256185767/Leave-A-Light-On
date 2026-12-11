package app.liuzhandeng;

import android.app.Activity;
import android.content.res.AssetManager;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Collections;

public final class MainActivity extends Activity {
    private static final String ASSET_HOST = "appassets.androidplatform.net";
    private static final String HOME_PATH = "/index.html";
    private static final String HOME_URL = "https://" + ASSET_HOST + HOME_PATH;
    private WebView webView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout layout = new FrameLayout(this);
        layout.setBackgroundColor(getColor(R.color.background));
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController bars = getWindow().getInsetsController();
            if (bars != null) {
                bars.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
            layout.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets space = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(space.left, space.top, space.right, space.bottom);
                return insets;
            });
        }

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
        setContentView(layout);
        layout.requestApplyInsets();

        if (savedInstanceState == null || webView.restoreState(savedInstanceState) == null) {
            webView.loadUrl(HOME_URL);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        webView.saveState(state);
    }

    @Override
    protected void onResume() {
        super.onResume();
        webView.onResume();
        // The shared page rechecks the reminder against the current wall clock.
        webView.evaluateJavascript("window.dispatchEvent(new Event('focus'))", null);
    }

    @Override
    protected void onPause() {
        // Reuse the page's cleanup so ambient audio does not keep playing in the background.
        webView.evaluateJavascript("window.dispatchEvent(new Event('pagehide'))", null);
        webView.onPause();
        super.onPause();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        String url = webView.getUrl();
        String route = url == null ? null : Uri.parse(url).getFragment();
        if ("company".equals(route) || "reminder".equals(route)) {
            webView.evaluateJavascript("window.location.hash = 'home'", null);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        ((FrameLayout) webView.getParent()).removeView(webView);
        webView.destroy();
        super.onDestroy();
    }

    private static final class LocalContent extends WebViewClient {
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
                return new WebResourceResponse(mimeType, encoding, assets.open("web" + path));
            } catch (IOException unavailable) {
                return notFound();
            }
        }

        private static boolean isLocal(Uri url) {
            return "https".equals(url.getScheme()) && ASSET_HOST.equals(url.getAuthority());
        }

        private static WebResourceResponse notFound() {
            return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                    Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
        }
    }
}
