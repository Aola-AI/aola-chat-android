package ai.aola.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ChatAddressTest {
    @Test
    public void buildsFullAddress() {
        assertEquals(
                "https://chat.aola.ai/c/my-shop?app=1&ref=android&lang=ka",
                ChatAddress.build("my-shop", null, "ka"));
    }

    @Test
    public void customRefKeptInvalidRefFallsBack() {
        assertEquals(
                "https://chat.aola.ai/c/my-shop?app=1&ref=android_v2",
                ChatAddress.build("my-shop", "android_v2", null));
        assertEquals(
                "https://chat.aola.ai/c/my-shop?app=1&ref=android",
                ChatAddress.build("my-shop", "Bad Ref!", null));
    }

    @Test
    public void oddLanguageOmitted() {
        for (String l : new String[] {"", "1x", "k", "<s>", "kat"}) {
            assertFalse(l, ChatAddress.build("my-shop", null, l).contains("lang="));
        }
    }

    @Test
    public void legacyLanguageCodesAreSentInTheirCurrentForm() {
        // Android's Locale.getLanguage() still returns the old ISO 639 codes of these three.
        assertEquals("https://chat.aola.ai/c/my-shop?app=1&ref=android&lang=he", ChatAddress.build("my-shop", null, "iw"));
        assertEquals("https://chat.aola.ai/c/my-shop?app=1&ref=android&lang=id", ChatAddress.build("my-shop", null, "in"));
        assertEquals("https://chat.aola.ai/c/my-shop?app=1&ref=android&lang=yi", ChatAddress.build("my-shop", null, "JI"));
        assertEquals("https://chat.aola.ai/c/my-shop?app=1&ref=android&lang=he", ChatAddress.build("my-shop", null, "he"));
    }

    @Test
    public void invalidSlugGivesNull() {
        for (String s : new String[] {
            "", "a", "-shop", "shop-", "Shop", "my_shop", "my/shop", "../x", "shop?x=1", "shop#x", null
        }) {
            assertNull(String.valueOf(s), ChatAddress.build(s, null, null));
        }
    }

    @Test
    public void tokenGoesInTheFragmentUnchanged() {
        assertEquals(
                "https://chat.aola.ai/c/my-shop?app=1&ref=android&lang=ka#id=aB3-_x.yZ9_-q.s-_0",
                ChatAddress.build("my-shop", null, "ka", "aB3-_x.yZ9_-q.s-_0"));
    }

    @Test
    public void noOrEmptyTokenGivesThe100Address() {
        assertEquals(ChatAddress.build("my-shop", null, "ka"), ChatAddress.build("my-shop", null, "ka", null));
        assertEquals(ChatAddress.build("my-shop", null, "ka"), ChatAddress.build("my-shop", null, "ka", ""));
    }

    @Test
    public void longestTokenKeptOneMoreDropped() {
        String longest = new String(new char[4092]).replace('\0', 'a') + ".b.c"; // 4096
        assertTrue(ChatAddress.build("my-shop", null, null, longest).endsWith("#id=" + longest));
        assertEquals(
                ChatAddress.build("my-shop", null, null),
                ChatAddress.build("my-shop", null, null, "a" + longest));
    }

    private static final String[] MALFORMED_TOKENS = {"a.b", "a.b.c.d", "a..c", ".b.c", "a.b.",
        "a b.c.d", "a#b.c.d", "a&x=1.b.c", "a%41.b.c", "a+b.c.d", "a/b.c.d", "a=.b.c", "\u00e4.b.c",
        "a.b.c\n"};

    @Test
    public void malformedTokenDropped() {
        for (String t : MALFORMED_TOKENS) {
            assertEquals(
                    "case of " + t.length() + " chars",
                    ChatAddress.build("my-shop", null, null),
                    ChatAddress.build("my-shop", null, null, t));
        }
    }

    @Test
    public void isUserTokenIsTheRuleBuildUses() {
        String longest = new String(new char[4092]).replace('\0', 'a') + ".b.c"; // 4096
        for (String t : new String[] {"aaaa.bbbb.cccc", "aB3-_x.yZ9_-q.s-_0", "a.b.c", longest}) {
            assertTrue(t.length() + " chars", ChatAddress.isUserToken(t));
            assertTrue(ChatAddress.build("my-shop", null, null, t).endsWith("#id=" + t));
        }
        assertFalse(ChatAddress.isUserToken(null));
        assertFalse(ChatAddress.isUserToken(""));
        assertFalse("4097 chars", ChatAddress.isUserToken("a" + longest));
        for (String t : MALFORMED_TOKENS) {
            assertFalse("case of " + t.length() + " chars", ChatAddress.isUserToken(t));
        }
    }

    @Test
    public void invalidSlugGivesNullEvenWithAToken() {
        assertNull(ChatAddress.build("Bad!", null, null, "aaaa.bbbb.cccc"));
    }

    @Test
    public void withoutUserTokenCutsOnlyTheFragment() {
        assertEquals(
                ChatAddress.build("my-shop", "x", "ka"),
                ChatAddress.withoutUserToken(ChatAddress.build("my-shop", "x", "ka", "aaaa.bbbb.cccc")));
        assertEquals(
                ChatAddress.build("my-shop", "x", "ka"),
                ChatAddress.withoutUserToken(ChatAddress.build("my-shop", "x", "ka")));
        assertNull(ChatAddress.withoutUserToken(null));
    }
}
