package ai.aola.chat;

import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.util.ArrayList;
import java.util.List;

/**
 * Test-only: lets every request through to the real network exactly as the library decides, and
 * writes down each one the library refused (answered itself, i.e. its "204 No Content").
 */
final class GuardRecorder extends ForwardingClient {
    private final List<String> refused = new ArrayList<>();

    private GuardRecorder(WebViewClient library) {
        super(library);
    }

    /** Wraps the client of the view's current WebView. Call on the main thread. */
    static GuardRecorder install(AolaChatView view) {
        WebView w = view.webView();
        GuardRecorder r = new GuardRecorder(w.getWebViewClient());
        w.setWebViewClient(r);
        return r;
    }

    synchronized List<String> refused() {
        return new ArrayList<>(refused);
    }

    @Override
    WebResourceResponse afterLibrary(WebResourceRequest request, WebResourceResponse fromLibrary) {
        if (fromLibrary != null) {
            synchronized (this) {
                refused.add(fromLibrary.getStatusCode() + " " + request.getMethod() + " "
                        + (request.isForMainFrame() ? "main " : "sub ") + request.getUrl());
            }
        }
        return fromLibrary;
    }
}
