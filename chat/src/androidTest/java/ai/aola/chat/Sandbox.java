package ai.aola.chat;

import android.os.SystemClock;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Test-only network sandbox around the library's own WebViewClient (see {@link ForwardingClient}):
 * a request the library lets through is answered here from memory instead of the network. So the
 * tests exercise the real policy while nothing leaves the emulator.
 *
 * <p>Pages are keyed by address without the query. Unknown addresses get an empty 404.
 */
final class Sandbox extends ForwardingClient {
    private final Map<String, String> pages = new HashMap<>();
    private final Set<String> failing = new HashSet<>();
    private final Set<String> empty = new HashSet<>();
    private final Map<String, Integer> served = new HashMap<>();
    private final Map<String, Long> held = new HashMap<>();
    private final List<String> finished = new ArrayList<>();
    private final List<String> requested = new ArrayList<>();

    private Sandbox(WebViewClient library) {
        super(library);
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
        empty.remove(key(address));
        return this;
    }

    /**
     * Requests for {@code address} get "204 No Content": WebView drops that navigation without an
     * error and stays where it was, as when a redirect is refused or the guard answers.
     */
    synchronized Sandbox noContent(String address) {
        empty.add(key(address));
        return this;
    }

    /** Requests for {@code address} fail like a dropped connection. */
    synchronized Sandbox fail(String address) {
        failing.add(key(address));
        return this;
    }

    /** Requests for {@code address} are answered only after {@code ms} (a slow network). */
    synchronized Sandbox hold(String address, long ms) {
        held.put(key(address), ms);
        return this;
    }

    /** How many requests for {@code address} reached the sandbox (got past the library), held or not. */
    synchronized int served(String address) {
        Integer n = served.get(key(address));
        return n == null ? 0 : n;
    }

    /** Every address the WebView reported in onPageFinished, in order (same-page changes too). */
    synchronized List<String> finished() {
        return new ArrayList<>(finished);
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        synchronized (this) {
            finished.add(url);
        }
        super.onPageFinished(view, url);
    }

    /** Every address that got past the library, in order, in full (query and fragment kept). */
    synchronized List<String> requested() {
        return new ArrayList<>(requested);
    }

    private static String key(String address) {
        int q = address.indexOf('?');
        String k = q >= 0 ? address.substring(0, q) : address;
        int h = k.indexOf('#');
        return h >= 0 ? k.substring(0, h) : k;
    }

    @Override
    WebResourceResponse afterLibrary(WebResourceRequest request, WebResourceResponse fromLibrary) {
        if (fromLibrary != null) {
            return fromLibrary;
        }
        synchronized (this) {
            requested.add(request.getUrl().toString());
        }
        String scheme = request.getUrl().getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return null; // data: and the like never touch the network
        }
        String k = key(request.getUrl().toString());
        Long delay;
        synchronized (this) {
            Integer n = served.get(k);
            served.put(k, n == null ? 1 : n + 1); // counted when it arrives, before any hold
            delay = held.get(k);
        }
        if (delay != null && delay > 0) {
            SystemClock.sleep(delay); // on a WebView network thread, like a slow answer
        }
        String html;
        synchronized (this) {
            if (failing.contains(k)) {
                return new WebResourceResponse("text/html", "utf-8", new InputStream() {
                    @Override
                    public int read() throws IOException {
                        throw new IOException("sandbox: connection dropped");
                    }
                });
            }
            if (empty.contains(k)) {
                return new WebResourceResponse("text/plain", "utf-8", 204, "No Content",
                        new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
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
}
