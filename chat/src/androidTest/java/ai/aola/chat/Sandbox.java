package ai.aola.chat;

import android.graphics.Bitmap;
import android.net.http.SslError;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Test-only network sandbox. It wraps the library's own WebViewClient and forwards every call to
 * it unchanged; the only thing it adds is that a request the library lets through is answered
 * here from memory instead of the network. So the tests exercise the real policy while nothing
 * leaves the emulator.
 *
 * <p>Pages are keyed by address without the query. Unknown addresses get an empty 404.
 */
@SuppressWarnings("deprecation")
final class Sandbox extends WebViewClient {
    private final WebViewClient library;
    private final Map<String, String> pages = new HashMap<>();
    private final Set<String> failing = new HashSet<>();
    private final Map<String, Integer> served = new HashMap<>();

    private Sandbox(WebViewClient library) {
        this.library = library;
    }

    /** Wraps the client of the view's current WebView. Call on the main thread. */
    static Sandbox install(AolaChatView view) {
        WebView w = view.webView();
        Sandbox s = new Sandbox(w.getWebViewClient());
        w.setWebViewClient(s);
        return s;
    }

    synchronized Sandbox serve(String address, String html) {
        pages.put(key(address), html);
        failing.remove(key(address));
        return this;
    }

    /** Requests for {@code address} fail like a dropped connection. */
    synchronized Sandbox fail(String address) {
        failing.add(key(address));
        return this;
    }

    /** How many requests for {@code address} reached the sandbox (got past the library). */
    synchronized int served(String address) {
        Integer n = served.get(key(address));
        return n == null ? 0 : n;
    }

    private static String key(String address) {
        int q = address.indexOf('?');
        String k = q >= 0 ? address.substring(0, q) : address;
        int h = k.indexOf('#');
        return h >= 0 ? k.substring(0, h) : k;
    }

    @Override
    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        WebResourceResponse fromLibrary = library.shouldInterceptRequest(view, request);
        if (fromLibrary != null) {
            return fromLibrary;
        }
        String scheme = request.getUrl().getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return null; // data: and the like never touch the network
        }
        String k = key(request.getUrl().toString());
        String html;
        synchronized (this) {
            Integer n = served.get(k);
            served.put(k, n == null ? 1 : n + 1);
            if (failing.contains(k)) {
                return new WebResourceResponse("text/html", "utf-8", new InputStream() {
                    @Override
                    public int read() throws IOException {
                        throw new IOException("sandbox: connection dropped");
                    }
                });
            }
            html = pages.get(k);
        }
        if (html == null) {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                    new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
        }
        return new WebResourceResponse("text/html", "utf-8",
                new ByteArrayInputStream(html.getBytes(Charset.forName("UTF-8"))));
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        return library.shouldOverrideUrlLoading(view, request);
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, String url) {
        return library.shouldOverrideUrlLoading(view, url);
    }

    @Override
    public void onPageStarted(WebView view, String url, Bitmap favicon) {
        library.onPageStarted(view, url, favicon);
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        library.onPageFinished(view, url);
    }

    @Override
    public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
        library.onReceivedError(view, request, error);
    }

    @Override
    public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
        library.onReceivedError(view, errorCode, description, failingUrl);
    }

    @Override
    public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
        library.onReceivedHttpError(view, request, response);
    }

    @Override
    public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
        library.onReceivedSslError(view, handler, error);
    }

    @Override
    public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
        return library.onRenderProcessGone(view, detail);
    }
}
