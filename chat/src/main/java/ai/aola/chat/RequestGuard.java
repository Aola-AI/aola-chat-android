package ai.aola.chat;

import java.util.Locale;
import java.util.Map;

/**
 * Keeps the chat view on the chat page, with no frames.
 *
 * <p>The WebView asks {@code shouldOverrideUrlLoading} only about some navigations: never about
 * an {@code https} page loading in a sub-frame, and never about a form POST. Every network request
 * does pass {@code shouldInterceptRequest}, so this check runs there. A request that loads a
 * document is refused unless it is the chat page in the main frame. A sub-frame document (a
 * request that asks for HTML or sends "Upgrade-Insecure-Requests") is always refused, even a chat
 * page: the chat page uses no frames, and the bridge would answer a frame's script as if it were
 * the page's. Scripts, styles, pictures and API calls of the chat page are left alone. Pure Java
 * so the JVM tests can run it.
 */
final class RequestGuard {
    private RequestGuard() {}

    /** True when the request must not reach the network. */
    static boolean blocks(String url, boolean mainFrame, Map<String, String> headers) {
        if (!mainFrame && !asksForHtml(headers)) {
            return false; // a resource of the page, not a document
        }
        if (url == null) {
            return true;
        }
        String scheme = schemeOf(url);
        if ("data".equals(scheme) || "blob".equals(scheme) || "about".equals(scheme)) {
            return false; // made in memory, never fetched
        }
        if (!mainFrame) {
            return true; // no network document ever loads in a frame, not even a chat page
        }
        return !LinkPolicy.isChatPage(url);
    }

    /**
     * Document loads say so: they ask for HTML first, or carry "Upgrade-Insecure-Requests".
     * Scripts, styles, pictures and API calls do neither.
     */
    private static boolean asksForHtml(Map<String, String> headers) {
        if (headers == null) {
            return false;
        }
        boolean document = false;
        for (Map.Entry<String, String> e : headers.entrySet()) {
            String name = e.getKey();
            if ("upgrade-insecure-requests".equalsIgnoreCase(name)) {
                document = true;
            } else if ("accept".equalsIgnoreCase(name) && e.getValue() != null
                    && e.getValue().trim().toLowerCase(Locale.ROOT).startsWith("text/html")) {
                document = true;
            }
        }
        return document;
    }

    /** The lower-case scheme, or null when the text has none. */
    private static String schemeOf(String url) {
        int colon = url.indexOf(':');
        return colon > 0 ? url.substring(0, colon).toLowerCase(Locale.ROOT) : null;
    }
}
