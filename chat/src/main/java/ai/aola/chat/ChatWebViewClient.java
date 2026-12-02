package ai.aola.chat;

import android.graphics.Bitmap;
import android.net.http.SslError;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.lang.ref.WeakReference;
import java.util.Collections;

/**
 * Keeps the chat view on the chat page. Only the main frame may navigate, and only to a chat page;
 * a main-frame navigation that follows recent user activation (Android's gesture flag) may open
 * outside the app instead, bounded by the one-second gate. Frames never load anything.
 */
final class ChatWebViewClient extends WebViewClient {
    private final WeakReference<AolaChatView> owner;

    ChatWebViewClient(AolaChatView owner) {
        this.owner = new WeakReference<>(owner);
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        return refuse(request.getUrl().toString(), request.isForMainFrame(), request.hasGesture(),
                request.isRedirect());
    }

    /** True when the navigation must not happen in the WebView. */
    private boolean refuse(String url, boolean mainFrame, boolean activated, boolean redirect) {
        if (!mainFrame) {
            return true; // the chat page uses no frames
        }
        AolaChatView chat = owner.get();
        if (chat != null && chat.isSwitching()) {
            // A chat is on its way, or the view waits for a sign-out to end (isSwitching() covers
            // both): the page still there (hidden) may not navigate at all, so it can't cancel the
            // switch or the sign-out, or put itself or another chat in its place. WebView does not
            // ask about the library's own loads; of what it asks about, only a server redirect of
            // the requested chat to another chat page goes on.
            if (chat.isSwitchLoad(url, redirect)) {
                chat.onRedirect(url);
                return false;
            }
            return true;
        }
        if (LinkPolicy.isChatPage(url)) {
            // Another business's chat page, reached by a tap, opens outside like any other link.
            // Without user activation (a redirect from an old slug, a reload) it stays allowed.
            if (chat != null && activated && chat.isOtherChat(url)) {
                chat.openLinkOutside(url);
                return true;
            }
            return false;
        }
        if (chat != null && activated) {
            chat.openLinkOutside(url);
        }
        return true;
    }

    @Override
    public void onPageStarted(WebView view, String url, Bitmap favicon) {
        AolaChatView chat = owner.get();
        if (chat != null) {
            chat.onPageStarted(view, url);
        }
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        AolaChatView chat = owner.get();
        if (chat != null) {
            chat.onPageFinished(view, url);
        }
    }

    @Override
    public void onPageCommitVisible(WebView view, String url) {
        AolaChatView chat = owner.get();
        if (chat != null) {
            chat.onPageCommitVisible(view, url);
        }
    }

    /**
     * The WebView does not ask {@link #shouldOverrideUrlLoading} about {@code https} pages in
     * sub-frames or about form POSTs, so documents are checked again here (see {@link
     * RequestGuard}). A refused one gets "204 No Content", which makes the WebView drop that
     * navigation and stay where it was.
     */
    @Override
    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        if (RequestGuard.blocks(request.getUrl().toString(), request.isForMainFrame(), request.getRequestHeaders())) {
            return new WebResourceResponse("text/plain", "utf-8", 204, "No Content",
                    Collections.<String, String>emptyMap(), new ByteArrayInputStream(new byte[0]));
        }
        return null;
    }

    @Override
    public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
        if (request.isForMainFrame()) {
            showRetry();
        }
    }

    /** A certificate problem never lets the load go on. */
    @Override
    public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
        handler.cancel();
        if (error != null && LinkPolicy.isChatPage(error.getUrl())) {
            showRetry();
        }
    }

    /**
     * The renderer crashed or was killed. Returning false would kill the whole app, so the chat
     * view replaces the WebView instead.
     */
    @Override
    public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
        AolaChatView chat = owner.get();
        if (chat != null) {
            chat.onRendererGone(view);
        } else {
            ViewParent parent = view.getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(view);
            }
            view.destroy();
        }
        return true;
    }

    private void showRetry() {
        AolaChatView chat = owner.get();
        if (chat != null) {
            chat.showRetry();
        }
    }
}
