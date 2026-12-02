package ai.aola.chat;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** Removes what {@code chat.aola.ai} stored in the app's WebView, for {@link AolaChat#signOut}. */
final class ChatStorage {
    /** Removes the chat's stored data. Called on the main thread. */
    interface Wiper {
        /**
         * Starts the removal and calls {@code done} on the main thread once it is over, whether it
         * worked or not. Extra calls of {@code done} are ignored.
         */
        void wipe(Context appContext, Runnable done);
    }

    /** A clear that has not finished after this long is given up, so sign-out always ends. */
    static final long CLEAR_TIMEOUT_MS = 5000;
    /** Runs on chat.aola.ai's origin and empties its localStorage, where the hosted page keeps its record. */
    private static final String CLEAR_PAGE = "<!doctype html><script>try{localStorage.clear()}catch(e){}</script>";

    /**
     * Deletes the chat origin's storage that {@link WebStorage#deleteOrigin} covers, then loads a
     * tiny page of the library's own on that origin which empties its localStorage (which
     * deleteOrigin leaves alone). Cookies are left as they are: the hosted page keeps nothing in
     * them, and Android can only delete all of the app's cookies at once, the app's own included.
     */
    static final Wiper SYSTEM = new Wiper() {
        @Override
        public void wipe(Context appContext, Runnable done) {
            LocalStorageClear clear = new LocalStorageClear(done);
            try {
                WebStorage.getInstance().deleteOrigin(AolaChat.CHAT_ORIGIN);
                clear.start(appContext);
            } catch (RuntimeException e) {
                clear.finish(); // the system WebView is missing or being updated: nothing can load
            }
        }
    };

    private ChatStorage() {}

    /**
     * A short-lived WebView, never attached to a window, that shows only {@link #CLEAR_PAGE}. It
     * finishes once: when the page has finished, when its renderer is gone, or after {@link
     * #CLEAR_TIMEOUT_MS}.
     */
    private static final class LocalStorageClear extends WebViewClient implements Runnable {
        private final Handler main = new Handler(Looper.getMainLooper());
        private final Runnable done;
        private WebView webView;
        private boolean finished;

        LocalStorageClear(Runnable done) {
            this.done = done;
        }

        /**
         * JavaScript is safe here: the only page is the library's own fixed one, network loads are
         * blocked, every navigation is refused, and there is no JavaScript interface.
         */
        @SuppressLint("SetJavaScriptEnabled")
        void start(Context appContext) {
            webView = new WebView(appContext);
            WebSettings s = webView.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setBlockNetworkLoads(true);
            s.setAllowFileAccess(false);
            s.setAllowContentAccess(false);
            webView.setWebViewClient(this);
            main.postDelayed(this, CLEAR_TIMEOUT_MS);
            webView.loadDataWithBaseURL(AolaChat.CHAT_ORIGIN + "/", CLEAR_PAGE, "text/html", "utf-8", null);
        }

        /** The timeout. */
        @Override
        public void run() {
            finish();
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return true;
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            finish(); // the page's script ran while it was parsed, before it finished
        }

        /** Returning true keeps the app alive; this WebView is destroyed and the clear ends. */
        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            finish();
            return true;
        }

        void finish() {
            if (finished) {
                return;
            }
            finished = true;
            main.removeCallbacks(this);
            if (webView != null) {
                webView.destroy();
                webView = null;
            }
            done.run();
        }
    }
}
