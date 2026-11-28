package ai.aola.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class CardMessageTest {
    private static String rep(char c, int n) {
        return new String(new char[n]).replace('\0', c);
    }

    private static String msg(String type, String url, String id, String kind) {
        return "{\"type\":\"" + type + "\",\"url\":\"" + url + "\",\"item_id\":\"" + id
                + "\",\"kind\":\"" + kind + "\"}";
    }

    private static String ok(String url) {
        return msg("aola:open", url, "a", "event");
    }

    @Test
    public void parsesValidCard() {
        CardMessage m = CardMessage.parse(
                "{\"type\":\"aola:open\",\"url\":\"https://shop.example.ge/e/1\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\"}");
        assertNotNull(m);
        assertEquals("https://shop.example.ge/e/1", m.url);
        assertEquals("a1b2c3d4", m.itemId);
        assertEquals("event", m.kind);
    }

    @Test
    public void parsesProductAndPort() {
        CardMessage m = CardMessage.parse(msg("aola:open", "https://shop.ge:8443/p?x=1#y", "a_b-9", "product"));
        assertNotNull(m);
        assertEquals("product", m.kind);
        assertNotNull(CardMessage.parse(ok("https://x.ge:65535/")));
        assertNotNull(CardMessage.parse(ok("https://x.ge:1/")));
    }

    @Test
    public void hostileMessagesIgnored() {
        String big = "{\"type\":\"aola:open\",\"url\":\"https://x.ge/" + rep('a', 5000)
                + "\",\"item_id\":\"a\",\"kind\":\"event\"}";
        for (String s : new String[] {
            null, "", "not json", "[]",
            msg("other", "https://x.ge", "a", "event"),
            ok("javascript:alert(1)"),
            ok("intent://x#Intent;end"),
            ok("http://x.ge"),
            msg("aola:open", "https://x.ge", "A B", "event"),
            msg("aola:open", "https://x.ge", "a", "listing"),
            "{\"type\":\"aola:open\",\"url\":5,\"item_id\":\"a\",\"kind\":\"event\"}",
            big
        }) {
            assertNull(String.valueOf(s), CardMessage.parse(s));
        }
    }

    @Test
    public void extraOrMissingKeysRejected() {
        String good = ok("https://x.ge/");
        assertNotNull(CardMessage.parse(good));
        assertNull(CardMessage.parse(good.replace("}", ",\"extra\":\"x\"}")));
        assertNull(CardMessage.parse("{\"type\":\"aola:open\",\"url\":\"https://x.ge/\",\"item_id\":\"a\"}"));
        assertNull(CardMessage.parse("{\"type\":\"aola:open\",\"url\":\"https://x.ge/\",\"kind\":\"event\"}"));
        assertNull(CardMessage.parse("{\"type\":\"aola:open\",\"item_id\":\"a\",\"kind\":\"event\"}"));
        assertNull(CardMessage.parse("{\"url\":\"https://x.ge/\",\"item_id\":\"a\",\"kind\":\"event\"}"));
        assertNull(CardMessage.parse("{}"));
    }

    @Test
    public void nonStringValuesRejected() {
        String[] bad = {"5", "null", "true", "{\"a\":1}", "[\"x\"]", "[]", "1.5"};
        for (String v : bad) {
            assertNull("type " + v, CardMessage.parse("{\"type\":" + v + ",\"url\":\"https://x.ge/\",\"item_id\":\"a\",\"kind\":\"event\"}"));
            assertNull("url " + v, CardMessage.parse("{\"type\":\"aola:open\",\"url\":" + v + ",\"item_id\":\"a\",\"kind\":\"event\"}"));
            assertNull("id " + v, CardMessage.parse("{\"type\":\"aola:open\",\"url\":\"https://x.ge/\",\"item_id\":" + v + ",\"kind\":\"event\"}"));
            assertNull("kind " + v, CardMessage.parse("{\"type\":\"aola:open\",\"url\":\"https://x.ge/\",\"item_id\":\"a\",\"kind\":" + v + "}"));
        }
    }

    @Test
    public void lengthBounds() {
        // item_id: 64 ok, 65 refused
        assertNotNull(CardMessage.parse(msg("aola:open", "https://x.ge/", rep('a', 64), "event")));
        assertNull(CardMessage.parse(msg("aola:open", "https://x.ge/", rep('a', 65), "event")));
        // type: 32 / 33 chars (both are not aola:open, so refused either way; must not crash)
        assertNull(CardMessage.parse(msg(rep('a', 32), "https://x.ge/", "a", "event")));
        assertNull(CardMessage.parse(msg(rep('a', 33), "https://x.ge/", "a", "event")));
        // kind: 16 / 17 chars
        assertNull(CardMessage.parse(msg("aola:open", "https://x.ge/", "a", rep('e', 16))));
        assertNull(CardMessage.parse(msg("aola:open", "https://x.ge/", "a", rep('e', 17))));
        // url: exactly 4096 chars fits the field bound but the raw message is then over 4096
        String prefix = "https://x.ge/";
        String u4096 = prefix + rep('a', 4096 - prefix.length());
        assertEquals(4096, u4096.length());
        assertNull(CardMessage.parse(ok(u4096))); // raw string > 4096
        assertNull(CardMessage.parse(ok(u4096 + "a")));
        // a url as long as the raw bound allows still works
        String raw = ok("https://x.ge/");
        int room = 4096 - raw.length();
        String longUrl = "https://x.ge/" + rep('a', room);
        String rawMax = ok(longUrl);
        assertEquals(4096, rawMax.length());
        assertNotNull(CardMessage.parse(rawMax));
        assertNull(CardMessage.parse(ok(longUrl + "a")));
    }

    @Test
    public void rawStringLimitCheckedBeforeParsing() {
        // 5000 chars of garbage: rejected by length alone (not valid JSON either way)
        assertNull(CardMessage.parse(rep('{', 5000)));
        assertNull(CardMessage.parse(rep(' ', 4097) + ok("https://x.ge/")));
        assertNotNull(CardMessage.parse(rep(' ', 4096 - ok("https://x.ge/").length()) + ok("https://x.ge/")));
    }

    @Test
    public void typeMustBeExact() {
        assertNull(CardMessage.parse(msg("AOLA:OPEN", "https://x.ge/", "a", "event")));
        assertNull(CardMessage.parse(msg("aola:open ", "https://x.ge/", "a", "event")));
        assertNull(CardMessage.parse(msg("", "https://x.ge/", "a", "event")));
    }

    @Test
    public void kindAndIdStrict() {
        assertNull(CardMessage.parse(msg("aola:open", "https://x.ge/", "a", "Event")));
        assertNull(CardMessage.parse(msg("aola:open", "https://x.ge/", "a", "")));
        assertNull(CardMessage.parse(msg("aola:open", "https://x.ge/", "", "event")));
        assertNull(CardMessage.parse(msg("aola:open", "https://x.ge/", "A", "event")));
        assertNull(CardMessage.parse(msg("aola:open", "https://x.ge/", "a.b", "event")));
        assertNull(CardMessage.parse(msg("aola:open", "https://x.ge/", "a\\n", "event")));
    }

    @Test
    public void hostileUrlsRejected() {
        for (String u : new String[] {
            "https://a@b.ge",
            "https://shop.ge@evil.com",
            "https://user:pw@shop.ge/",
            "https://x.ge\\\\evil.com",
            "https://x.ge/a\\\\b",
            "https://x.ge/a b",
            "https://x.ge/a\\u0000b",
            "https://x.ge/a\\u001fb",
            "https://x.ge/a\\u007fb",
            "https://x.ge/a\\nb",
            "https://x.ge/a\\tb",
            "https://x.ge/a\\u00a0b",
            "https://x.ge/a\\u2028b",
            " https://x.ge/",
            "https://x.ge/ ",
            "https://x.ge:99999/",
            "https://x.ge:0/",
            "https://x.ge:65536/",
            "https:///path",
            "https://",
            "https:x.ge",
            "/e/1",
            "//x.ge/e",
            "HTTP://x.ge/",
            "ftp://x.ge/",
            "file:///x",
            "data:text/html,x",
            "mailto:a@b.ge",
            ""
        }) {
            assertNull(u, CardMessage.parse(ok(u)));
        }
    }

    @Test
    public void invisibleAndNonAsciiCharactersInUrlsRejected() {
        // Unicode format characters (zero-width, direction overrides, soft hyphen, BOM) can make a
        // link look like another one, and no card link needs a character outside printable ASCII:
        // a real link carries its non-ASCII parts percent-encoded or as punycode.
        for (String u : new String[] {
            "https://x.ge/a\\u200bb",         // zero-width space
            "https://x.ge/a\\u200cb",         // zero-width non-joiner
            "https://x.ge/a\\u200db",         // zero-width joiner
            "https://x.ge/a\\u200eb",         // left-to-right mark
            "https://x.ge/a\\u202eb",         // right-to-left override
            "https://x.ge/a\\u2066b",         // left-to-right isolate
            "https://x.ge/a\\u2060b",         // word joiner
            "https://x.ge/a\\ufeffb",         // byte order mark
            "https://x.ge/a\\u00adb",         // soft hyphen
            "https://shop.ge\\u200b.evil.com/",
            "https://x.ge/\\u10e4\\u10dd\\u10e2\\u10dd", // Georgian letters, not percent-encoded
            "https://x.ge/caf\\u00e9",        // é
            "https://\\u0430pple.com/",       // Cyrillic а in the host
            "https://x.ge/\\ud83d\\ude00",    // an emoji (a surrogate pair)
            "https://x.ge/a\\u0080b",         // C1 control
            "https://x.ge/a\\u00ffb"
        }) {
            assertNull(u, CardMessage.parse(ok(u)));
        }
        // The same links written the way browsers send them still work.
        assertNotNull(CardMessage.parse(ok("https://x.ge/%E1%83%A4%E1%83%9D%E1%83%A2%E1%83%9D")));
        assertNotNull(CardMessage.parse(ok("https://x.ge/caf%C3%A9")));
        assertNotNull(CardMessage.parse(ok("https://xn--80ak6aa92e.com/")));
        assertNotNull(CardMessage.parse(ok("https://x.ge/a-b_c.d~e!$&'()*+,;=:@/?q=1&r=%20#f")));
    }

    @Test
    public void uppercaseSchemeAllowed() {
        assertNotNull(CardMessage.parse(ok("HTTPS://x.ge/")));
    }

    @Test
    public void nestedMessagesRefusedBeforeParsing() {
        assertNull(CardMessage.parse("{\"a\":" + rep('[', 4000)));
        assertNull(CardMessage.parse(rep('[', 4000)));
        assertNull(CardMessage.parse("{\"type\":\"aola:open\",\"url\":\"https://x.ge/\",\"item_id\":\"a\",\"kind\":\"event\",\"z\":[]}"));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 500; i++) sb.append("{\"a\":");
        assertNull(CardMessage.parse(sb.toString()));
        assertNull(CardMessage.parse("{\"type\":{\"b\":1},\"url\":\"https://x.ge/\",\"item_id\":\"a\",\"kind\":\"event\"}"));
        assertNotNull(CardMessage.parse(ok("https://x.ge/")));
    }
}
