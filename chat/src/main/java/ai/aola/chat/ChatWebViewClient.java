package ai.aola.chat;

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
 * Keeps the chat view on the chat page. Every navigation in any frame is refused unless it is the
 * chat page; a link the visitor tapped in the main frame may open outside the app instead.
 */
final class ChatWebViewClient extends WebViewClient {
    private final WeakReference<AolaChatView> owner;

    ChatWebViewClient(AolaChatView owner) {
        this.owner = new WeakReference<>(owner);
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        return refuse(request.getUrl().toString(), request.isForMainFrame(), request.hasGesture());
    }

    /** API 21 to 23, which do not say which frame asked or whether the visitor tapped. */
    @Override
    @SuppressWarnings("deprecation")
    public boolean shouldOverrideUrlLoading(WebView view, String url) {
        return refuse(url, true, true);
    }

    /** True when the navigation must not happen in the WebView. */
    private boolean refuse(String url, boolean mainFrame, boolean tapped) {
        if (LinkPolicy.isChatPage(url)) {
            return false;
        }
        AolaChatView chat = owner.get();
        if (chat != null && mainFrame && tapped) {
            chat.openLinkOutside(url);
        }
        return true;
    }

    /**
     * The WebView does not ask {@link #shouldOverrideUrlLoading} about {@code https} pages in
     * sub-frames or about form POSTs, so documents are checked again here. A refused one gets
     * "204 No Content", which makes the WebView drop that navigation and stay where it was.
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

    /** API 21 and 22, where this is called only for the main frame. */
    @Override
    @SuppressWarnings("deprecation")
    public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
        showRetry();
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
