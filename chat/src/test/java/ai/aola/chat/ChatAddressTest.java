package ai.aola.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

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
}
