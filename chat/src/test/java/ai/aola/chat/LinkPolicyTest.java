package ai.aola.chat;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LinkPolicyTest {
    @Test
    public void chatPageAccepted() {
        for (String u : new String[] {
            "https://chat.aola.ai/c/test-shop",
            "HTTPS://Chat.Aola.AI/c/test-shop",
            "https://chat.aola.ai:443/c/test-shop",
            "https://chat.aola.ai/c/test-shop?app=1&ref=android&lang=ka",
            "https://chat.aola.ai/c/ab1",
            "https://chat.aola.ai:0443/c/test-shop",
            "https://chat.aola.ai:/c/test-shop",
            "https://chat.aola.ai/c/test-shop#x"
        }) {
            assertTrue(u, LinkPolicy.isChatPage(u));
        }
    }

    @Test
    public void lookAlikesRefused() {
        for (String u : new String[] {
            "http://chat.aola.ai/c/test-shop",
            "https://chat.aola.ai.evil.com/",
            "https://evil.com/?https://chat.aola.ai",
            "https://chat.aola.ai@evil.com/",
            "https://user:pw@chat.aola.ai/",
            "https://user:pw@chat.aola.ai/c/test-shop",
            "https://chat.aola.ai:8443/",
            "https://chat.aola.ai:8443/c/test-shop",
            "https://xchat.aola.ai/",
            "https://chat.aola.ai./",
            "https://chat.aola.ai./c/test-shop",
            "javascript:alert(1)",
            "file:///etc/hosts",
            "content://x",
            "intent://chat.aola.ai#Intent;end",
            "data:text/html,hi",
            "about:blank",
            "not a url",
            "",
            null
        }) {
            assertFalse(String.valueOf(u), LinkPolicy.isChatPage(u));
        }
    }

    @Test
    public void wrongPathRefused() {
        for (String u : new String[] {
            "https://chat.aola.ai/",
            "https://chat.aola.ai",
            "https://chat.aola.ai/w/v1/x",
            "https://chat.aola.ai/c/",
            "https://chat.aola.ai/c/a/b",
            "https://chat.aola.ai/c/Bad",
            "https://chat.aola.ai/c/test-shop/",
            "https://chat.aola.ai/c/x",
            "https://chat.aola.ai/c/-shop",
            "https://chat.aola.ai/c/shop-",
            "https://chat.aola.ai/c/my_shop",
            "https://chat.aola.ai//c/test-shop",
            "https://chat.aola.ai/c/test-shop%2Fx",
            "https://chat.aola.ai/c/../c/test-shop",
            "https://chat.aola.ai/c/test-shop;x",
            "https://chat.aola.ai/c/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        }) {
            assertFalse(u, LinkPolicy.isChatPage(u));
        }
    }

    @Test
    public void backslashAndOpaqueAttacksRefused() {
        for (String u : new String[] {
            "https://chat.aola.ai\\@evil.com/c/test-shop",
            "https://evil.com\\@chat.aola.ai/c/test-shop",
            "https://chat.aola.ai/c/test%2dshop",
            "https://chat.%61ola.ai/c/test-shop",
            "https:chat.aola.ai/c/test-shop",
            "https:/chat.aola.ai/c/test-shop",
            "https://chat.aola.ai/c/test-shop\n",
            " https://chat.aola.ai/c/test-shop"
        }) {
            assertFalse(u, LinkPolicy.isChatPage(u));
        }
    }

    @Test
    public void outsideOnlySafeSchemes() {
        for (String u : new String[] {"https://x.ge/a", "HTTPS://x.ge", "mailto:a@b.ge", "tel:+995555"}) {
            assertTrue(u, LinkPolicy.canOpenOutside(u));
        }
        for (String u : new String[] {
            "http://x.ge",
            "javascript:alert(1)",
            "intent://x#Intent;end",
            "file:///x",
            "content://x",
            "data:text/html,x",
            "myapp://open",
            "https://x.ge:99999/",
            "sms:1",
            "market://details?id=x",
            null
        }) {
            assertFalse(String.valueOf(u), LinkPolicy.canOpenOutside(u));
        }
    }

    @Test
    public void chatSlugOfChatPagesOnly() {
        org.junit.Assert.assertEquals("test-shop", LinkPolicy.chatSlug("https://chat.aola.ai/c/test-shop?app=1"));
        org.junit.Assert.assertNull(LinkPolicy.chatSlug("https://chat.aola.ai/"));
        org.junit.Assert.assertNull(LinkPolicy.chatSlug("https://evil.com/c/test-shop"));
        org.junit.Assert.assertNull(LinkPolicy.chatSlug(null));
    }
}
