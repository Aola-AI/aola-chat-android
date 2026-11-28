package ai.aola.chat;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Decides which addresses the chat view may load and which may be handed to other apps. Every
 * check works on the parts of a parsed {@link URI}, never on string prefixes, and any parse
 * problem means refused.
 */
final class LinkPolicy {
    private static final Pattern CHAT_PATH = Pattern.compile("/c/[a-z0-9][a-z0-9-]{1,38}[a-z0-9]");

    private LinkPolicy() {}

    /** True only for {@code https://chat.aola.ai/c/<slug>} (any query), nothing else. */
    static boolean isChatPage(String url) {
        URI uri = parse(url);
        if (uri == null || uri.isOpaque()) {
            return false;
        }
        String scheme = uri.getScheme();
        if (scheme == null || !"https".equals(scheme.toLowerCase(Locale.ROOT))) {
            return false;
        }
        if (uri.getRawUserInfo() != null) {
            return false;
        }
        String host = uri.getHost();
        if (host == null || !ChatAddress.HOST.equals(host.toLowerCase(Locale.ROOT))) {
            return false;
        }
        int port = uri.getPort();
        if (port != -1 && port != 443) {
            return false;
        }
        String path = uri.getRawPath();
        return path != null && CHAT_PATH.matcher(path).matches();
    }

    /** The slug of a chat page address, or null when it is not a chat page. */
    static String chatSlug(String url) {
        return isChatPage(url) ? parse(url).getRawPath().substring("/c/".length()) : null;
    }

    /** True for https links (with a host, no user info), mailto and tel; everything else is refused. */
    static boolean canOpenOutside(String url) {
        URI uri = parse(url);
        if (uri == null) {
            return false;
        }
        String scheme = uri.getScheme();
        if (scheme == null) {
            return false;
        }
        switch (scheme.toLowerCase(Locale.ROOT)) {
            case "https":
                return !uri.isOpaque()
                        && uri.getHost() != null
                        && uri.getRawUserInfo() == null
                        && isValidPort(uri.getPort());
            case "mailto":
            case "tel":
                return true;
            default:
                return false;
        }
    }

    /** True for "no port" (-1) or a real TCP port; refuses things like {@code :99999}. */
    static boolean isValidPort(int port) {
        return port == -1 || (port >= 1 && port <= 65535);
    }

    static URI parse(String url) {
        if (url == null) {
            return null;
        }
        try {
            return new URI(url);
        } catch (URISyntaxException e) {
            return null;
        }
    }
}
