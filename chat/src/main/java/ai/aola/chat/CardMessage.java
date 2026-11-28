package ai.aola.chat;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * A card message sent by the chat page. The text comes from a web page, so every value is treated
 * as hostile: {@link #parse} returns null unless every rule holds.
 */
final class CardMessage {
    static final int MAX_RAW = 4096;
    private static final int MAX_TYPE = 32;
    private static final int MAX_URL = 4096;
    private static final int MAX_ITEM_ID = 64;
    private static final int MAX_KIND = 16;
    private static final String TYPE = "aola:open";
    private static final Pattern ITEM_ID = Pattern.compile("[a-z0-9_-]{1,64}");

    final String url;
    final String itemId;
    final String kind;

    private CardMessage(String url, String itemId, String kind) {
        this.url = url;
        this.itemId = itemId;
        this.kind = kind;
    }

    /** Returns the card, or null when the message is refused. */
    static CardMessage parse(String json) {
        // The size check comes first, before any parsing.
        if (json == null || json.length() > MAX_RAW) {
            return null;
        }
        // A card is one flat object. Refuse arrays and nested objects before parsing: Android's
        // parser has no nesting limit and deep nesting could overflow the bridge thread's stack.
        if (json.indexOf('[') >= 0) {
            return null;
        }
        int open = json.indexOf('{');
        if (open < 0 || json.indexOf('{', open + 1) >= 0) {
            return null;
        }
        JSONObject obj;
        try {
            JSONTokener tokener = new JSONTokener(json);
            obj = new JSONObject(tokener);
            if (tokener.nextClean() != 0) { // text after the object
                return null;
            }
        } catch (JSONException | RuntimeException | StackOverflowError e) {
            return null;
        }
        if (obj.length() != 4) {
            return null;
        }
        String type = stringOf(obj, "type", MAX_TYPE);
        String url = stringOf(obj, "url", MAX_URL);
        String itemId = stringOf(obj, "item_id", MAX_ITEM_ID);
        String kind = stringOf(obj, "kind", MAX_KIND);
        if (type == null || url == null || itemId == null || kind == null) {
            return null;
        }
        if (!TYPE.equals(type)) {
            return null;
        }
        if (!"event".equals(kind) && !"product".equals(kind)) {
            return null;
        }
        if (!ITEM_ID.matcher(itemId).matches() || !isSafeUrl(url)) {
            return null;
        }
        return new CardMessage(url, itemId, kind);
    }

    /** The value of {@code key} when it is a String no longer than {@code max}, else null. */
    private static String stringOf(JSONObject obj, String key, int max) {
        Object v = obj.opt(key);
        if (!(v instanceof String)) {
            return null;
        }
        String s = (String) v;
        return s.length() <= max ? s : null;
    }

    /**
     * True for an absolute https address with a host, no user info and a real port, written in
     * printable ASCII only. That refuses spaces, control characters, backslashes, Unicode format
     * characters (zero-width ones such as U+200B, direction overrides such as U+202E) and every
     * other non-ASCII character: a real link carries those percent-encoded or as punycode.
     */
    private static boolean isSafeUrl(String url) {
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c <= 0x20 || c >= 0x7f || c == '\\' || Character.getType(c) == Character.FORMAT) {
                return false;
            }
        }
        URI uri = LinkPolicy.parse(url);
        if (uri == null || uri.isOpaque() || !uri.isAbsolute()) {
            return false;
        }
        String scheme = uri.getScheme();
        if (scheme == null || !"https".equals(scheme.toLowerCase(Locale.ROOT))) {
            return false;
        }
        String host = uri.getHost();
        return host != null
                && !host.isEmpty()
                && uri.getRawUserInfo() == null
                && LinkPolicy.isValidPort(uri.getPort());
    }
}
