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

    /** Makes the WebView for one attempt to clear localStorage. Called on the main thread. */
    interface WebViewSource {
        WebView newWebView(Context appContext);
    }

    /** An attempt to clear localStorage that has not finished after this long has failed. */
    static final long CLEAR_TIMEOUT_MS = 5000;
    /** A failed attempt (no WebView, renderer gone, timeout) is followed by one more, then sign-out ends. */
    static final int CLEAR_ATTEMPTS = 2;
    /** Runs on chat.aola.ai's origin and empties its localStorage, where the hosted page keeps its record. */
    private static final String CLEAR_PAGE = "<!doctype html><script>try{localStorage.clear()}catch(e){}</script>";

    static final WebViewSource SYSTEM_WEBVIEWS = new WebViewSource() {
        @Override
        public WebView newWebView(Context appContext) {
            return new WebView(appContext);
        }
    };
    /** Where each attempt to clear localStorage gets its WebView. Tests replace it. */
    static volatile WebViewSource webViews = SYSTEM_WEBVIEWS;

    /**
     * Deletes the chat origin's storage that {@link WebStorage#deleteOrigin} covers, then loads a
     * tiny page of the library's own on that origin which empties its localStorage (which
     * deleteOrigin leaves alone), with one more attempt if that fails. Cookies are left as they
     * are: the hosted page keeps its record in localStorage, and Android can only delete all of the
     * app's cookies at once, the app's own included.
     */
    static final Wiper SYSTEM = new Wiper() {
        @Override
        public void wipe(Context appContext, Runnable done) {
            try {
                WebStorage.getInstance().deleteOrigin(AolaChat.CHAT_ORIGIN);
            } catch (RuntimeException e) {
                // No usable WebView right now; the localStorage clear still gets its attempts.
            }
            new LocalStorageClear(appContext, done, CLEAR_ATTEMPTS - 1).start();
        }
    };

    private ChatStorage() {}

    /**
     * One attempt: a short-lived WebView, never attached to a window, that shows only {@link
     * #CLEAR_PAGE}. It ends once: it worked when the page has finished; it failed when the WebView
     * can't be made or set up, its renderer is gone, or after {@link #CLEAR_TIMEOUT_MS}. After a
     * failure with attempts left, a new attempt with a new WebView follows; otherwise {@code done}
     * runs.
     */
    private static final class LocalStorageClear extends WebViewClient implements Runnable {
        private final Handler main = new Handler(Looper.getMainLooper());
        private final Context appContext;
        private final Runnable done;
        /** Attempts left after this one. */
        private final int retries;
        private WebView webView;
        private boolean ended;

        LocalStorageClear(Context appContext, Runnable done, int retries) {
            this.appContext = appContext;
            this.done = done;
            this.retries = retries;
        }

        /**
         * JavaScript is safe here: the only page is the library's own fixed one, network loads are
         * blocked, every navigation is refused, and there is no JavaScript interface.
         */
        @SuppressLint("SetJavaScriptEnabled")
        void start() {
            try {
                webView = webViews.newWebView(appContext);
                WebSettings s = webView.getSettings();
                s.setJavaScriptEnabled(true);
                s.setDomStorageEnabled(true);
                s.setBlockNetworkLoads(true);
                s.setAllowFileAccess(false);
                s.setAllowContentAccess(false);
                webView.setWebViewClient(this);
                main.postDelayed(this, CLEAR_TIMEOUT_MS);
                webView.loadDataWithBaseURL(AolaChat.CHAT_ORIGIN + "/", CLEAR_PAGE, "text/html", "utf-8", null);
            } catch (RuntimeException e) {
                // The system WebView is missing, being updated, or used by another process of the app.
                end(false);
            }
        }

        /** The timeout. */
        @Override
        public void run() {
            end(false);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return true;
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            end(true); // the page's script ran while it was parsed, before it finished
        }

        /** Returning true keeps the app alive; this attempt's WebView is destroyed and it failed. */
        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            end(false);
            return true;
        }

        private void end(boolean cleared) {
            if (ended) {
                return;
            }
            ended = true;
            main.removeCallbacks(this);
            if (webView != null) {
                WebView w = webView;
                webView = null;
                try {
                    w.destroy();
                } catch (RuntimeException e) {
                    // Nothing more to free; the sign-out must still end.
                }
            }
            if (cleared || retries == 0) {
                done.run();
                return;
            }
            final LocalStorageClear next = new LocalStorageClear(appContext, done, retries - 1);
            main.post(new Runnable() { // not inside this WebView's own callback
                @Override
                public void run() {
                    next.start();
                }
            });
        }
    }
}
