package ai.aola.chat;

import java.util.Locale;
import java.util.Map;

/**
 * Keeps every frame of the chat view on the chat page.
 *
 * <p>The WebView asks {@code shouldOverrideUrlLoading} only about some navigations: never about
 * an {@code https} page loading in a sub-frame, and never about a form POST. Every network request
 * does pass {@code shouldInterceptRequest}, so this check runs there: a request that loads a
 * document (the main frame, or a sub-frame that asks for HTML) is refused unless it is the chat
 * page. Scripts, styles, pictures and API calls of the chat page are left alone. Pure Java so the
 * JVM tests can run it.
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
        return !LinkPolicy.isChatPage(url);
    }

    /** Document loads ask for HTML first; scripts, styles, pictures and API calls do not. */
    private static boolean asksForHtml(Map<String, String> headers) {
        if (headers == null) {
            return false;
        }
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if ("accept".equalsIgnoreCase(e.getKey()) && e.getValue() != null) {
                return e.getValue().trim().toLowerCase(Locale.ROOT).startsWith("text/html");
            }
        }
        return false;
    }

    /** The lower-case scheme, or null when the text has none. */
    private static String schemeOf(String url) {
        int colon = url.indexOf(':');
        return colon > 0 ? url.substring(0, colon).toLowerCase(Locale.ROOT) : null;
    }
}
