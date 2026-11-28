package ai.aola.chat;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.FrameLayout;
import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shows a business's Aola chat. Add it to a layout like any other view, then call {@link
 * #load(String)}.
 *
 * <p>Only the chat page itself is ever shown. A link to anything else opens outside your app (in
 * the browser, or the mail or phone app), and only while the chat is on screen and in front. Taps
 * on cards go to the listener set with {@link AolaChat#setOnCardTapListener}.
 *
 * <p>Call its methods on the main thread.
 */
public class AolaChatView extends FrameLayout {
    static final String BRIDGE_NAME = "AolaAndroid";
    /** Bridge messages allowed to wait for the main thread at once; more are dropped. */
    private static final int MAX_WAITING_MESSAGES = 16;

    private final ActionGate gate = new ActionGate(new ActionGate.Clock() {
        @Override
        public long now() {
            return SystemClock.elapsedRealtime();
        }
    });
    private final AtomicInteger waitingMessages = new AtomicInteger();
    /** Changes whenever another chat or a new WebView is shown; older bridge messages are dropped. */
    private volatile int page;
    private Button retry;
    private WebView webView;
    private String address;
    private boolean destroyed;

    /** Creates the view. Nothing loads until {@link #load(String)} is called. */
    public AolaChatView(Context context) {
        super(context);
        init();
    }

    /** Creates the view from a layout file. Nothing loads until {@link #load(String)} is called. */
    public AolaChatView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        retry = new Button(getContext());
        retry.setText(R.string.aola_chat_retry);
        retry.setVisibility(GONE);
        retry.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                retry();
            }
        });
        addView(retry, new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        if (!isInEditMode()) {
            attachNewWebView();
        }
    }

    /**
     * Shows the chat with this slug. Calling it again with another slug switches to that chat;
     * calling it with the same slug keeps the conversation as it is.
     *
     * @param slug the chat's address name, as in {@code https://chat.aola.ai/c/<slug>}. An
     *     invalid slug stops the chat and shows nothing.
     */
    public void load(String slug) {
        load(slug, null);
    }

    /**
     * Shows the chat with this slug and tells the business where the visitor came from.
     *
     * @param slug the chat's address name, as in {@code https://chat.aola.ai/c/<slug>}. An
     *     invalid slug stops the chat and shows nothing.
     * @param ref a short label for where the chat was opened, 1 to 40 characters from {@code
     *     a-z}, {@code 0-9}, {@code _} and {@code -}; null or invalid means {@code "android"}
     */
    public void load(String slug, String ref) {
        if (destroyed) {
            return;
        }
        String next = ChatAddress.build(slug, ref, Locale.getDefault().getLanguage());
        if (next == null) {
            stopAndHide();
            return;
        }
        if (next.equals(address) && !isShowingRetry()) {
            return; // already showing this chat
        }
        address = next;
        showChat();
    }

    private void stopAndHide() {
        address = null;
        page++;
        retry.setVisibility(GONE);
        if (webView != null) {
            webView.stopLoading();
            if (webView.getUrl() != null) {
                webView.loadUrl("about:blank");
            }
            webView.setVisibility(INVISIBLE);
        }
    }

    private void showChat() {
        page++;
        if (webView == null && !attachNewWebView()) {
            offerRetry();
            return;
        }
        retry.setVisibility(GONE);
        webView.setVisibility(VISIBLE);
        webView.loadUrl(address);
    }

    private void retry() {
        if (!destroyed && address != null) {
            showChat();
        }
    }

    /** The main frame failed to load: hide the WebView's error page and offer a retry. */
    void showRetry() {
        if (destroyed) {
            return;
        }
        if (webView != null) {
            webView.stopLoading();
            webView.setVisibility(INVISIBLE);
        }
        offerRetry();
    }

    /** Shows the retry button, unless there is no chat to go back to. */
    private void offerRetry() {
        retry.setVisibility(address != null ? VISIBLE : GONE);
    }

    /**
     * The renderer of {@code gone} crashed or was killed. That WebView can never be used again, so
     * it is replaced by a fresh one, and the visitor can retry.
     */
    void onRendererGone(WebView gone) {
        if (gone != webView) {
            return; // a WebView this view already let go of
        }
        page++;
        webView = null;
        removeView(gone);
        gone.destroy();
        if (attachNewWebView()) {
            webView.setVisibility(INVISIBLE);
        }
        offerRetry();
    }

    /**
     * Frees the WebView for good. Call it from your screen's {@code onDestroy} when you embed the
     * view yourself ({@link AolaChatActivity} does it for you). After it, the view shows nothing,
     * ignores {@link #load(String)} and never calls your card listener. It is safe to call twice.
     */
    public void destroy() {
        destroyed = true;
        address = null;
        page++;
        retry.setVisibility(GONE);
        if (webView != null) {
            WebView w = webView;
            webView = null;
            removeView(w);
            w.destroy();
        }
    }

    private boolean attachNewWebView() {
        WebView w = createWebView();
        if (w == null) {
            return false;
        }
        webView = w;
        addView(w, 0, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return true;
    }

    /**
     * JavaScript and the bridge are safe in this WebView because the only page it ever shows is the
     * chat page on {@code https://chat.aola.ai}: {@link ChatWebViewClient} and {@link RequestGuard}
     * refuse every other page in every frame, and the bridge checks the address again before it
     * acts on a message.
     */
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @SuppressWarnings("deprecation") // the file-URL settings are deprecated but still honoured
    private WebView createWebView() {
        WebView w;
        try {
            w = new WebView(getContext());
        } catch (RuntimeException e) {
            return null; // the system WebView is missing or being updated; the retry tries again
        }
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setGeolocationEnabled(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        if (Build.VERSION.SDK_INT >= 26) {
            s.setSafeBrowsingEnabled(true);
        }
        w.setWebViewClient(new ChatWebViewClient(this));
        w.setWebChromeClient(new ChatChromeClient());
        w.addJavascriptInterface(new Bridge(this), BRIDGE_NAME);
        return w;
    }

    /** True while the chat is on screen, in front, and its WebView is showing. */
    private boolean canAct() {
        WebView w = webView;
        return w != null
                && isAttachedToWindow()
                && isShown()
                && w.getVisibility() == VISIBLE
                && hasWindowFocus();
    }

    /** True when {@code url} is a chat page with another slug than the chat shown here. */
    boolean isOtherChat(String url) {
        String slug = LinkPolicy.chatSlug(url);
        if (slug == null) {
            return false;
        }
        WebView w = webView;
        String pageSlug = w != null ? LinkPolicy.chatSlug(w.getUrl()) : null;
        String loadedSlug = LinkPolicy.chatSlug(address);
        if (pageSlug == null && loadedSlug == null) {
            return false; // no chat shown yet, so there is nothing to be "other" than
        }
        return !slug.equals(pageSlug) && !slug.equals(loadedSlug);
    }

    /**
     * A main-frame navigation away from the chat page that follows recent user activation
     * (Android's gesture flag). The flag can stay set for a short while after a tap, so the
     * one-second gate bounds how often this can open anything.
     */
    void openLinkOutside(String url) {
        // Checked before the gate, so a refused link never uses up the one-second window.
        if (LinkPolicy.canOpenOutside(url) && gate.tryAcquire(canAct())) {
            openOutside(url);
        }
    }

    /** The bridge's main-thread step: act on a card message from the page. */
    void deliver(String json) {
        WebView w = webView;
        if (w == null || !LinkPolicy.isChatPage(w.getUrl())) {
            return;
        }
        CardMessage message = CardMessage.parse(json);
        if (message == null || !gate.tryAcquire(canAct())) {
            return;
        }
        boolean handled = false;
        AolaCardTapListener listener = AolaChat.cardTapListener();
        if (listener != null) {
            try {
                handled = listener.onCardTap(getContext(), new AolaCard(message));
            } catch (Exception e) {
                // Includes checked exceptions that Kotlin code can throw without declaring them.
                handled = false; // a bug in the app's listener must not take the chat down
            }
        }
        if (!handled) {
            openOutside(message.url);
        }
    }

    /** Hands an already checked address to another app. Never throws. */
    private void openOutside(String url) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        Context context = getContext();
        if (AolaChat.activityOf(context) == null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            // No app can open it, or the one that could refuses us: nothing to do.
        }
    }

    // Package-private, for tests.

    WebView webView() {
        return webView;
    }

    boolean isShowingRetry() {
        return retry.getVisibility() == VISIBLE;
    }

    View retryView() {
        return retry;
    }

    /**
     * The object the page calls as {@code window.AolaAndroid}. It runs on a WebView thread, holds
     * the view only weakly, and does nothing itself: it hands the text to the main thread, where
     * {@link #deliver} checks it.
     */
    private static final class Bridge {
        private final WeakReference<AolaChatView> owner;
        private final Handler main = new Handler(Looper.getMainLooper());

        Bridge(AolaChatView view) {
            owner = new WeakReference<>(view);
        }

        @JavascriptInterface
        public void postMessage(final String message) {
            AolaChatView view = owner.get();
            if (view == null || message == null || message.length() > CardMessage.MAX_RAW) {
                return;
            }
            if (view.waitingMessages.incrementAndGet() > MAX_WAITING_MESSAGES) {
                view.waitingMessages.decrementAndGet();
                return; // the page is flooding; keep the main thread free
            }
            final int sentOnPage = view.page;
            main.post(new Runnable() {
                @Override
                public void run() {
                    AolaChatView v = owner.get();
                    if (v == null) {
                        return;
                    }
                    v.waitingMessages.decrementAndGet();
                    if (v.page == sentOnPage) {
                        v.deliver(message);
                    }
                }
            });
        }
    }
}
