package ai.aola.chat;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class RequestGuardTest {
    private static final String NAV_ACCEPT =
            "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8";

    private static Map<String, String> headers(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    private static Map<String, String> frameNavigation() {
        return headers("Accept", NAV_ACCEPT, "Upgrade-Insecure-Requests", "1");
    }

    @Test
    public void chatPageAllowedOnlyInTheMainFrame() {
        assertFalse(RequestGuard.blocks("https://chat.aola.ai/c/test-shop?app=1", true, frameNavigation()));
        assertFalse(RequestGuard.blocks("https://chat.aola.ai/c/test-shop?app=1", true, Collections.<String, String>emptyMap()));
        // The chat page uses no frames, so no chat page (this business's or another's) may load in one.
        assertTrue(RequestGuard.blocks("https://chat.aola.ai/c/test-shop", false, frameNavigation()));
        assertTrue(RequestGuard.blocks("https://chat.aola.ai/c/other-shop?app=1", false, frameNavigation()));
        assertTrue(RequestGuard.blocks("https://chat.aola.ai/c/test-shop", false, headers("Accept", "text/html")));
        assertTrue(RequestGuard.blocks("https://chat.aola.ai/c/test-shop", false, headers("Upgrade-Insecure-Requests", "1")));
    }

    @Test
    public void otherPagesInTheMainFrameBlocked() {
        // Main-frame loads that skip shouldOverrideUrlLoading (form POSTs, back/forward) still
        // only ever reach the chat page.
        for (String u : new String[] {
            "https://evil.com/",
            "http://chat.aola.ai/c/test-shop",
            "https://chat.aola.ai/",
            "https://chat.aola.ai/c/test-shop/",
            "https://chat.aola.ai.evil.com/c/test-shop",
            "https://user@chat.aola.ai/c/test-shop",
            "HTTPS://EVIL.COM/",
            "https://evil.com/?https://chat.aola.ai/c/test-shop"
        }) {
            assertTrue(u, RequestGuard.blocks(u, true, Collections.<String, String>emptyMap()));
        }
    }

    @Test
    public void otherPagesInSubFramesBlocked() {
        for (String u : new String[] {
            "https://evil.com/frame",
            "http://evil.com/frame",
            "https://chat.aola.ai/other",
            "https://www.youtube.com/embed/x"
        }) {
            assertTrue(u, RequestGuard.blocks(u, false, frameNavigation()));
            assertTrue(u, RequestGuard.blocks(u, false, headers("accept", "TEXT/HTML, */*")));
            assertTrue(u, RequestGuard.blocks(u, false, headers("Accept", " text/html")));
        }
    }

    @Test
    public void subresourcesOfTheChatPageAllowed() {
        // Scripts, styles, images, fonts and API calls of the chat page must keep working.
        String[][] cases = {
            {"https://chat.aola.ai/assets/app.js", "*/*"},
            {"https://chat.aola.ai/assets/app.css", "text/css,*/*;q=0.1"},
            {"https://cdn.example.com/a.png", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"},
            {"https://api.example.com/v1/x", "application/json"},
            {"https://fonts.example.com/f.woff2", "*/*"}
        };
        for (String[] c : cases) {
            assertFalse(c[0], RequestGuard.blocks(c[0], false, headers("Accept", c[1])));
        }
        assertFalse(RequestGuard.blocks("https://cdn.example.com/x", false, Collections.<String, String>emptyMap()));
        assertFalse(RequestGuard.blocks("https://cdn.example.com/x", false, null));
    }

    @Test
    public void inMemoryDocumentsLeftToTheWebView() {
        // data:, blob: and about: documents never touch the network: only the app itself or the
        // chat page's own script can create them, and they get no new origin to act from.
        assertFalse(RequestGuard.blocks("data:text/html;base64,", true, Collections.<String, String>emptyMap()));
        assertFalse(RequestGuard.blocks("blob:https://chat.aola.ai/x", false, frameNavigation()));
        assertFalse(RequestGuard.blocks("about:srcdoc", false, frameNavigation()));
    }

    @Test
    public void otherSchemesBlocked() {
        for (String u : new String[] {
            "file:///sdcard/x.html",
            "content://com.example/x",
            "intent://x#Intent;end",
            "ftp://evil.com/",
            "javascript:alert(1)",
            "chrome://crash",
            "nocolon"
        }) {
            assertTrue(u, RequestGuard.blocks(u, true, Collections.<String, String>emptyMap()));
            assertTrue(u, RequestGuard.blocks(u, false, frameNavigation()));
        }
    }

    @Test
    public void unparsableDocumentBlockedButSubresourceLeftAlone() {
        assertTrue(RequestGuard.blocks("https://evil.com/a b", true, Collections.<String, String>emptyMap()));
        assertTrue(RequestGuard.blocks("https://evil.com/a b", false, frameNavigation()));
        assertTrue(RequestGuard.blocks(null, true, null));
        // java.net.URI refuses some characters browsers accept; a picture must still load.
        assertFalse(RequestGuard.blocks("https://cdn.example.com/a.png?x=[1]", false, headers("Accept", "image/*")));
    }

    @Test
    public void upgradeInsecureRequestsMarksADocumentEvenWithoutHtmlAccept() {
        // A sub-frame document request whose Accept does not start with text/html (a different
        // order or a bare */*) is still a document when the browser says "Upgrade-Insecure-Requests".
        String[] accepts = {"*/*", "application/xhtml+xml,text/html", "image/avif,text/html"};
        for (String accept : accepts) {
            Map<String, String> h = headers("Accept", accept, "Upgrade-Insecure-Requests", "1");
            assertTrue(accept, RequestGuard.blocks("https://evil.com/frame", false, h));
            assertTrue(accept, RequestGuard.blocks("https://chat.aola.ai/c/test-shop", false, h));
        }
        assertTrue(RequestGuard.blocks("https://evil.com/frame", false, headers("upgrade-insecure-requests", "1")));
        assertTrue(RequestGuard.blocks("https://evil.com/frame", false, headers("UPGRADE-INSECURE-REQUESTS", "")));
    }

    @Test
    public void htmlAcceptAloneMarksADocument() {
        assertTrue(RequestGuard.blocks("https://evil.com/frame", false, headers("Accept", "text/html")));
        // Without either signal it stays a resource of the page.
        assertFalse(RequestGuard.blocks("https://evil.com/x", false, headers("Accept", "*/*")));
        assertFalse(RequestGuard.blocks("https://evil.com/x", false, headers("Accept", "application/xhtml+xml,text/html")));
    }
}
