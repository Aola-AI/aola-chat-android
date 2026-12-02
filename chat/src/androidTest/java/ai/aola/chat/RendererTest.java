package ai.aola.chat;

import static ai.aola.chat.TestSupport.VALID_CARD;
import static ai.aola.chat.TestSupport.onMain;
import static ai.aola.chat.TestSupport.sleep;
import static ai.aola.chat.TestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * On Android an unhandled renderer crash kills the whole app. The chat must survive it, offer a
 * retry, and come back on a fresh WebView with the same lock-down.
 */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class RendererTest {
    private ActivityScenario<TestHostActivity> scenario;
    private AolaChatView view;
    private RecordingListener listener;
    private final String address = ChatAddress.build("test-shop", null, Locale.getDefault().getLanguage());

    @Before
    public void setUp() {
        scenario = ActivityScenario.launch(TestHostActivity.class);
        final AtomicReference<AolaChatView> ref = new AtomicReference<>();
        scenario.onActivity(a -> {
            AolaChatView v = new AolaChatView(a);
            a.root.addView(v, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ref.set(v);
        });
        view = ref.get();
        TestSupport.lastView = view;
        waitUntil("window focus", 10_000, () -> view.hasWindowFocus());
        listener = new RecordingListener();
        AolaChat.setOnCardTapListener(listener);
    }

    @After
    public void tearDown() {
        AolaChat.setOnCardTapListener(null);
        TestSupport.destroy(view); // so no later sign-out reaches it (its new WebView has no sandbox)
        scenario.close();
    }

    private void loadChatOffline(String html) {
        Sandbox sandbox = onMain(() -> Sandbox.install(view));
        sandbox.serve(address, html);
        onMain(() -> view.load("test-shop"));
        waitUntil("chat loaded", 10_000, () -> address.equals(view.webView().getUrl())
                && view.webView().getProgress() == 100);
    }

    private void assertFreshLockedDownWebView(WebView old) {
        onMain(() -> {
            WebView w = view.webView();
            assertNotSame(old, w);
            assertSame(view, w.getParent());
            assertTrue(view.isShowingRetry());
            assertTrue(w.getVisibility() != View.VISIBLE);
            assertTrue(w.getSettings().getJavaScriptEnabled());
            assertFalse(w.getSettings().getAllowFileAccess());
            assertFalse(w.getSettings().getAllowContentAccess());
            assertTrue(w.getWebViewClient() instanceof ChatWebViewClient);
            assertTrue(w.getWebChromeClient() instanceof ChatChromeClient);
            assertNull("nothing loads before the visitor asks", w.getUrl());
        });
    }

    private void retryComesBack() {
        Sandbox sandbox = onMain(() -> Sandbox.install(view));
        sandbox.serve(address, "<p>back</p>");
        onMain(() -> assertTrue(view.retryView().performClick()));
        waitUntil("chat back", 10_000, () -> !view.isShowingRetry()
                && view.webView().getVisibility() == View.VISIBLE
                && address.equals(view.webView().getUrl())
                && view.webView().getProgress() == 100);
        onMain(() -> view.deliver(VALID_CARD));
        assertEquals("bridge works on the new WebView", 1, listener.count());
    }

    @Test
    public void realRendererCrashIsSurvived() {
        loadChatOffline("<p>chat</p>");
        final WebView old = onMain(() -> view.webView());
        // Test-only: the app itself asks the WebView to crash its renderer. A page cannot do
        // this (the library refuses chrome: navigations), and the library never loads it.
        onMain(() -> old.loadUrl("chrome://crash"));
        waitUntil("replaced after the crash", 15_000, () -> view.webView() != old && view.isShowingRetry());
        assertFreshLockedDownWebView(old);
        retryComesBack();
    }

    @Test
    public void rendererGoneCallbackReplacesTheWebView() {
        loadChatOffline("<p>chat</p>");
        final WebView old = onMain(() -> view.webView());
        final WebViewClient c = onMain(() -> old.getWebViewClient());
        assertTrue(onMain(() -> c.onRenderProcessGone(old, Fakes.rendererGone(false))));
        assertFreshLockedDownWebView(old);

        // A late callback for the WebView that is already gone changes nothing.
        final WebView current = onMain(() -> view.webView());
        assertTrue(onMain(() -> c.onRenderProcessGone(old, Fakes.rendererGone(true))));
        onMain(() -> assertSame(current, view.webView()));
        retryComesBack();
    }

    @Test
    public void rendererGoneWithNoChatLoadedOffersNoRetry() {
        // load("Bad!") means "show nothing"; a renderer crash must not bring up a retry button
        // that has no chat to go back to.
        onMain(() -> view.load("Bad!"));
        final WebView old = onMain(() -> view.webView());
        final WebViewClient c = onMain(() -> old.getWebViewClient());
        assertTrue(onMain(() -> c.onRenderProcessGone(old, Fakes.rendererGone(true))));
        onMain(() -> {
            assertNotSame(old, view.webView());
            assertFalse(view.isShowingRetry());
            assertTrue(view.webView().getVisibility() != View.VISIBLE);
        });
    }

    @Test
    public void rendererGoneAfterDestroyDoesNotRecreate() {
        loadChatOffline("<p>chat</p>");
        final WebView old = onMain(() -> view.webView());
        final WebViewClient c = onMain(() -> old.getWebViewClient());
        onMain(() -> view.destroy());
        assertTrue(onMain(() -> c.onRenderProcessGone(old, Fakes.rendererGone(true))));
        onMain(() -> {
            assertNull(view.webView());
            assertEquals("only the retry view is left", 1, view.getChildCount());
            view.load("test-shop"); // ignored after destroy
            view.deliver(VALID_CARD);
            assertNull(view.webView());
        });
        assertEquals(0, listener.count());
    }

    @Test
    public void publicDestroyStopsListenerCallsAndIsSafeTwice() {
        loadChatOffline("<p>chat</p>");
        onMain(() -> view.destroy());
        onMain(() -> {
            view.deliver(VALID_CARD);
            view.destroy(); // a second call changes nothing and does not crash
            view.load("test-shop"); // ignored
            view.deliver(VALID_CARD);
            assertNull(view.webView());
        });
        sleep(300);
        assertEquals(0, listener.count());
    }
}
