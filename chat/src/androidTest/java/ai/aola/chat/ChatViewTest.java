package ai.aola.chat;

import static ai.aola.chat.TestSupport.CARD_URL;
import static ai.aola.chat.TestSupport.CHAT;
import static ai.aola.chat.TestSupport.VALID_CARD;
import static ai.aola.chat.TestSupport.onMain;
import static ai.aola.chat.TestSupport.showAsChatPageAndWait;
import static ai.aola.chat.TestSupport.sleep;
import static ai.aola.chat.TestSupport.sleepPastThrottle;
import static ai.aola.chat.TestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class ChatViewTest {
    private ActivityScenario<TestHostActivity> scenario;
    private AolaChatView view;
    private StartedIntents started;
    private RecordingListener listener;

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
        started = new StartedIntents();
        listener = new RecordingListener();
        AolaChat.setOnCardTapListener(listener);
    }

    @After
    public void tearDown() {
        AolaChat.setOnCardTapListener(null);
        TestSupport.destroy(view); // so no later sign-out reaches it
        if (started != null) {
            started.close();
        }
        if (scenario != null) {
            scenario.close();
        }
    }

    private WebViewClient client() {
        return onMain(() -> view.webView().getWebViewClient());
    }

    @Test
    public void webViewIsLockedDown() {
        onMain(() -> {
            WebView w = view.webView();
            WebSettings s = w.getSettings();
            assertTrue(s.getJavaScriptEnabled());
            assertTrue(s.getDomStorageEnabled());
            assertFalse(s.getAllowFileAccess());
            assertFalse(s.getAllowContentAccess());
            assertFalse(s.getAllowFileAccessFromFileURLs());
            assertFalse(s.getAllowUniversalAccessFromFileURLs());
            assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, s.getMixedContentMode());
            assertFalse(s.getJavaScriptCanOpenWindowsAutomatically());
            assertFalse(s.supportMultipleWindows());
            assertTrue(s.getSafeBrowsingEnabled());
            assertTrue(w.getWebViewClient() instanceof ChatWebViewClient);
            assertTrue(w.getWebChromeClient() instanceof ChatChromeClient);
            // Nothing loads until the app asks for a chat.
            assertNull(w.getUrl());
            assertFalse(view.isShowingRetry());
        });
    }

    @Test
    public void activityDeclaredSafely() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        ActivityInfo info = c.getPackageManager().getActivityInfo(
                new ComponentName(c, AolaChatActivity.class), PackageManager.GET_META_DATA);
        assertFalse("must not be exported", info.exported);
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
                info.softInputMode & WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST);
        // Android always adds mcc|mnc; nothing else may be handled by the activity itself.
        int handled = info.configChanges & ~(ActivityInfo.CONFIG_MCC | ActivityInfo.CONFIG_MNC);
        assertEquals("recreated normally on rotation", 0, handled);
    }

    @Test
    public void navigationPolicy() {
        final WebViewClient c = client();
        final WebView w = onMain(() -> view.webView());

        // The chat page loads in the main frame only; no frame may load anything.
        onMain(() -> {
            assertFalse(c.shouldOverrideUrlLoading(w, Fakes.request(CHAT + "?app=1", true, true)));
            assertTrue(c.shouldOverrideUrlLoading(w, Fakes.request(CHAT, false, false)));
            assertTrue(c.shouldOverrideUrlLoading(w, Fakes.request(CHAT, false, true)));
        });
        assertTrue(started.all().isEmpty());

        // A link to another site leaves the app, once.
        onMain(() -> assertTrue(c.shouldOverrideUrlLoading(w, Fakes.request("https://evil.com", true, true))));
        assertEquals(Collections.singletonList("https://evil.com"), started.views());
        Intent opened = started.all().get(0);
        assertTrue(opened.hasCategory(Intent.CATEGORY_BROWSABLE));
        assertNull(opened.getComponent());
        assertNull(opened.getSelector());
        started.clear();

        // Dangerous schemes are refused and open nothing, even with a fresh throttle window.
        sleepPastThrottle();
        for (final String bad : new String[] {
            "intent://scan/#Intent;scheme=zxing;package=com.example;end",
            "intent:#Intent;action=android.settings.SETTINGS;end",
            "javascript:alert(1)",
            "file:///sdcard/Download/x.html",
            "content://com.example.provider/x",
            "data:text/html,<script>alert(1)</script>",
            "http://evil.com/",
            "market://details?id=com.example",
            "myapp://pay?to=me",
            "chrome://crash",
            "https://user:pw@evil.com/",
            "not a url"
        }) {
            onMain(() -> {
                assertTrue(bad, c.shouldOverrideUrlLoading(w, Fakes.request(bad, true, true)));
            });
        }
        assertTrue(started.all().toString(), started.all().isEmpty());

        // Refused links did not use up the throttle: a good link right after them still opens.
        onMain(() -> assertTrue(c.shouldOverrideUrlLoading(w, Fakes.request("mailto:hi@example.com", true, true))));
        assertEquals(Collections.singletonList("mailto:hi@example.com"), started.views());
        started.clear();

        // A sub-frame never opens anything; a navigation without recent user activation neither.
        sleepPastThrottle();
        onMain(() -> {
            assertTrue(c.shouldOverrideUrlLoading(w, Fakes.request("https://evil.com", false, true)));
            assertTrue(c.shouldOverrideUrlLoading(w, Fakes.request("https://evil.com", true, false)));
        });
        assertTrue(started.all().isEmpty());

        // A tel: link after recent user activation opens the phone app.
        sleepPastThrottle();
        onMain(() -> assertTrue(c.shouldOverrideUrlLoading(w, Fakes.request("tel:+995555000000", true, true))));
        assertEquals(Collections.singletonList("tel:+995555000000"), started.views());
    }

    @Test
    public void bridgeIgnoredWhenNotOnChatPage() {
        // Nothing loaded yet.
        onMain(() -> view.deliver(VALID_CARD));
        // about:blank.
        onMain(() -> view.webView().loadUrl("about:blank"));
        waitUntil("about:blank", 5_000, () -> "about:blank".equals(view.webView().getUrl()));
        onMain(() -> view.deliver(VALID_CARD));
        // Same host but not a chat page.
        onMain(() -> view.webView().loadDataWithBaseURL("https://chat.aola.ai/", "<p>x</p>",
                "text/html", "utf-8", "https://chat.aola.ai/"));
        // (WebView reports this document by its data: address, which is not the chat page either.)
        waitUntil("host root", 5_000, () -> !"about:blank".equals(view.webView().getUrl())
                && view.webView().getProgress() == 100);
        onMain(() -> assertFalse(LinkPolicy.isChatPage(view.webView().getUrl())));
        onMain(() -> view.deliver(VALID_CARD));
        sleep(300);
        assertEquals(0, listener.count());
        assertTrue(started.all().isEmpty());

        // On the chat page the same message is delivered.
        showAsChatPageAndWait(view, "<p>chat</p>");
        onMain(() -> view.deliver(VALID_CARD));
        assertEquals(1, listener.count());

        // After the WebView navigated away, it is ignored again.
        sleepPastThrottle();
        onMain(() -> view.webView().loadUrl("about:blank"));
        waitUntil("left the chat", 5_000, () -> "about:blank".equals(view.webView().getUrl()));
        onMain(() -> view.deliver(VALID_CARD));
        assertEquals(1, listener.count());
    }

    @Test
    public void listenerGetsTheCardAndTrueStartsNothing() {
        showAsChatPageAndWait(view, "<p>chat</p>");
        listener.answer = RecordingListener.Answer.HANDLED;
        onMain(() -> view.deliver(VALID_CARD));
        assertEquals(1, listener.count());
        AolaCard card = listener.cards().get(0);
        assertEquals(CARD_URL, card.getUrl().toString());
        assertEquals("a1b2c3d4", card.getItemId());
        assertEquals("event", card.getKind());
        assertSame(view.getContext(), listener.contexts().get(0));
        sleep(300);
        assertTrue(started.all().isEmpty());
    }

    @Test
    public void listenerThrowsFallsBackToBrowser() {
        showAsChatPageAndWait(view, "<p>chat</p>");
        listener.answer = RecordingListener.Answer.THROW;
        onMain(() -> view.deliver(VALID_CARD));
        assertEquals(1, listener.count());
        assertEquals(Collections.singletonList(CARD_URL), started.views());
        // The chat is still alive and keeps working.
        sleepPastThrottle();
        listener.answer = RecordingListener.Answer.HANDLED;
        onMain(() -> view.deliver(VALID_CARD));
        assertEquals(2, listener.count());
        assertEquals(1, started.views().size());
        assertTrue(onMain(() -> LinkPolicy.isChatPage(view.webView().getUrl())));
    }

    @Test
    public void checkedExceptionFromListenerFallsBackToBrowser() {
        showAsChatPageAndWait(view, "<p>chat</p>");
        listener.answer = RecordingListener.Answer.THROW_CHECKED;
        onMain(() -> view.deliver(VALID_CARD));
        assertEquals(1, listener.count());
        assertEquals(Collections.singletonList(CARD_URL), started.views());
        assertTrue(onMain(() -> LinkPolicy.isChatPage(view.webView().getUrl())));
    }

    @Test
    public void otherChatPageOpensOutsideButSameSlugAndScriptNavigationsStay() {
        showAsChatPageAndWait(view, "<p>chat</p>");
        final WebViewClient c = client();
        final WebView w = onMain(() -> view.webView());
        final String other = "https://chat.aola.ai/c/other-shop";

        // A tapped link to another business's chat opens outside once; the WebView stays put.
        onMain(() -> assertTrue(c.shouldOverrideUrlLoading(w, Fakes.request(other, true, true))));
        assertEquals(Collections.singletonList(other), started.views());
        assertEquals(CHAT, onMain(() -> view.webView().getUrl()));
        started.clear();

        // A tapped link to the same slug stays in the chat, and so does a navigation nobody
        // tapped (a redirect from an old slug, a reload).
        sleepPastThrottle();
        onMain(() -> {
            assertFalse(c.shouldOverrideUrlLoading(w, Fakes.request(CHAT + "?x=1", true, true)));
            assertFalse(c.shouldOverrideUrlLoading(w, Fakes.request(CHAT + "?x=1", true, false)));
            assertFalse(c.shouldOverrideUrlLoading(w, Fakes.request(other, true, false)));
            // A chat page in a sub-frame is refused, and nothing opens outside.
            assertTrue(c.shouldOverrideUrlLoading(w, Fakes.request(other, false, true)));
            assertTrue(c.shouldOverrideUrlLoading(w, Fakes.request(other, false, false)));
        });
        assertTrue(started.all().isEmpty());
    }

    @Test
    public void falseOpensBrowser() {
        showAsChatPageAndWait(view, "<p>chat</p>");
        listener.answer = RecordingListener.Answer.NOT_HANDLED;
        onMain(() -> view.deliver(VALID_CARD));
        assertEquals(1, listener.count());
        assertEquals(Collections.singletonList(CARD_URL), started.views());
    }

    @Test
    public void noListenerOpensBrowser() {
        AolaChat.setOnCardTapListener(null);
        showAsChatPageAndWait(view, "<p>chat</p>");
        onMain(() -> view.deliver(VALID_CARD));
        assertEquals(Collections.singletonList(CARD_URL), started.views());
    }

    @Test
    public void openFromApplicationContext() {
        Context app = ApplicationProvider.getApplicationContext();
        AolaChat.open(app, "my-shop");
        List<Intent> all = started.all();
        assertEquals(1, all.size());
        Intent i = all.get(0);
        assertEquals(AolaChatActivity.class.getName(), i.getComponent().getClassName());
        assertEquals("my-shop", i.getStringExtra("ai.aola.chat.SLUG"));
        assertNull(i.getStringExtra("ai.aola.chat.REF"));
        assertTrue("needs a new task from a non-activity context",
                (i.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);

        // From an activity it stays in the app's own task.
        started.clear();
        scenario.onActivity(a -> AolaChat.open(a, "my-shop", "promo"));
        i = started.all().get(0);
        assertEquals("promo", i.getStringExtra("ai.aola.chat.REF"));
        assertEquals(0, i.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Test
    public void invalidSlugLoadsNothing() {
        onMain(() -> {
            view.load("Bad!");
            assertNull(view.webView().getUrl());
            assertFalse(view.isShowingRetry());
        });
    }

    @Test
    public void retryShownOnErrorAndReloads() {
        final String address = ChatAddress.build("test-shop", null, Locale.getDefault().getLanguage());
        final Sandbox sandbox = onMain(() -> Sandbox.install(view));
        sandbox.fail(address);
        onMain(() -> view.load("test-shop"));
        waitUntil("retry shown", 10_000, () -> view.isShowingRetry());
        onMain(() -> assertTrue(view.webView().getVisibility() != View.VISIBLE));
        assertEquals(1, sandbox.served(address));

        sandbox.serve(address, "<p>chat</p>");
        onMain(() -> assertTrue(view.retryView().performClick()));
        waitUntil("reloaded", 10_000, () -> !view.isShowingRetry()
                && view.webView().getVisibility() == View.VISIBLE
                && view.webView().getProgress() == 100
                && address.equals(view.webView().getUrl()));
        assertEquals(2, sandbox.served(address));
    }

    @Test
    public void subresourceErrorsDoNotShowRetry() {
        final Sandbox sandbox = onMain(() -> Sandbox.install(view));
        final String address = ChatAddress.build("test-shop", null, Locale.getDefault().getLanguage());
        sandbox.serve(address, "<img src='https://chat.aola.ai/missing.png'>"
                + "<iframe src='https://chat.aola.ai/c/broken-frame'></iframe>");
        sandbox.fail("https://chat.aola.ai/missing.png").fail("https://chat.aola.ai/c/broken-frame");
        onMain(() -> view.load("test-shop"));
        waitUntil("loaded", 10_000, () -> view.webView().getProgress() == 100);
        sleep(500);
        assertEquals("the picture was asked for", 1, sandbox.served("https://chat.aola.ai/missing.png"));
        assertEquals("no frame loads, not even a chat page", 0, sandbox.served("https://chat.aola.ai/c/broken-frame"));
        onMain(() -> assertFalse(view.isShowingRetry()));
    }

    @Test
    public void slugChangeLoadsNewAddressAndInvalidSlugHides() {
        final String lang = Locale.getDefault().getLanguage();
        final String first = ChatAddress.build("test-shop", null, lang);
        final String second = ChatAddress.build("other-shop", "promo", lang);
        final Sandbox sandbox = onMain(() -> Sandbox.install(view));
        sandbox.serve(first, "<p>one</p>").serve(second, "<p>two</p>");

        onMain(() -> view.load("test-shop"));
        waitUntil("first", 10_000, () -> first.equals(view.webView().getUrl())
                && view.webView().getProgress() == 100
                && view.webView().getVisibility() == View.VISIBLE && !view.isSwitching());

        // The same address again, once it shows, does not reload (the conversation stays).
        onMain(() -> view.load("test-shop", (String) null));
        sleep(300);
        assertEquals(1, sandbox.served(first));

        onMain(() -> view.load("other-shop", "promo"));
        waitUntil("second", 10_000, () -> second.equals(view.webView().getUrl())
                && view.webView().getProgress() == 100);
        assertEquals(1, sandbox.served(second));

        // An invalid slug stops the old chat and hides the WebView, with no retry.
        onMain(() -> view.load("Bad!"));
        waitUntil("hidden", 5_000, () -> view.webView().getVisibility() != View.VISIBLE
                && !view.isShowingRetry()
                && !LinkPolicy.isChatPage(view.webView().getUrl()));
        onMain(() -> view.deliver(VALID_CARD));
        assertEquals(0, listener.count());

        // A valid slug brings it back.
        onMain(() -> view.load("test-shop"));
        waitUntil("first again", 10_000, () -> first.equals(view.webView().getUrl())
                && view.webView().getVisibility() == View.VISIBLE);
    }

    @Test
    public void cardsWorkInTheFullScreenActivity() throws Exception {
        // The visibility checks must pass in the library's own screen (system bars, insets). The
        // first load goes to a local dead-end proxy and fails; the retry is answered from memory.
        assumeTrue("this WebView cannot override its proxy", LocalDeadEndProxy.isSupported());
        started.close(); // let the activity start
        scenario.close();
        scenario = null;
        Context app = ApplicationProvider.getApplicationContext();
        Intent intent = new Intent(app, AolaChatActivity.class).putExtra("ai.aola.chat.SLUG", "test-shop");
        final String address = ChatAddress.build("test-shop", null, Locale.getDefault().getLanguage());
        try (LocalDeadEndProxy proxy = new LocalDeadEndProxy();
                ActivityScenario<AolaChatActivity> s = ActivityScenario.launch(intent)) {
            final AtomicReference<AolaChatView> ref = new AtomicReference<>();
            s.onActivity(a -> ref.set(a.chatView()));
            final AolaChatView chat = ref.get();
            TestSupport.lastView = chat;
            waitUntil("first load failed", 15_000, chat::isShowingRetry);
            final Sandbox sandbox = onMain(() -> Sandbox.install(chat));
            sandbox.serve(address, "<p>chat</p>");
            onMain(() -> assertTrue(chat.retryView().performClick()));
            waitUntil("chat shown", 10_000, () -> chat.webView().getVisibility() == View.VISIBLE
                    && address.equals(chat.webView().getUrl())
                    && chat.webView().getProgress() == 100
                    && chat.hasWindowFocus());
            onMain(() -> chat.deliver(VALID_CARD));
            assertEquals(1, listener.count());
        }
    }

    @Test
    public void activityRecreatesWithSameAddress() throws Exception {
        // The real activity loads its address by itself. Every WebView request of this process goes
        // to a local dead-end proxy, so nothing reaches chat.aola.ai (the loads simply fail).
        assumeTrue("this WebView cannot override its proxy", LocalDeadEndProxy.isSupported());
        started.close(); // let the activity start
        scenario.close();
        scenario = null;
        Context app = ApplicationProvider.getApplicationContext();
        Intent intent = new Intent(app, AolaChatActivity.class)
                .putExtra("ai.aola.chat.SLUG", "test-shop")
                .putExtra("ai.aola.chat.REF", "recreate-test");
        final String expected = ChatAddress.build("test-shop", "recreate-test", Locale.getDefault().getLanguage());
        try (LocalDeadEndProxy proxy = new LocalDeadEndProxy();
                ActivityScenario<AolaChatActivity> s = ActivityScenario.launch(intent)) {
            final AtomicReference<String> before = new AtomicReference<>();
            s.onActivity(a -> before.set(a.chatView().webView().getUrl()));
            assertEquals(expected, before.get());
            assertFalse("the first load reached the proxy", proxy.awaitRequests(1).isEmpty());

            s.recreate();
            s.onActivity(a -> {
                assertEquals("test-shop", a.getIntent().getStringExtra("ai.aola.chat.SLUG"));
                assertEquals("recreate-test", a.getIntent().getStringExtra("ai.aola.chat.REF"));
                assertNotNull(a.chatView().webView());
                assertEquals(expected, a.chatView().webView().getUrl());
            });
            List<String> requests = proxy.awaitRequests(2);
            assertTrue("both loads reached the proxy: " + requests, requests.size() >= 2);
            for (String r : requests) {
                assertTrue("only the chat page was asked for: " + requests, r.startsWith("CONNECT chat.aola.ai:443 "));
            }
        }
    }

    @Test
    public void openWithOptionsPutsTheTokenInAnExtraOnly() {
        Context app = ApplicationProvider.getApplicationContext();
        AolaChat.open(app, "my-shop", new AolaChat.Options().ref("promo").userToken("aaaa.bbbb.cccc"));
        Intent i = started.all().get(0);
        assertEquals(AolaChatActivity.class.getName(), i.getComponent().getClassName());
        assertEquals("my-shop", i.getStringExtra("ai.aola.chat.SLUG"));
        assertEquals("promo", i.getStringExtra("ai.aola.chat.REF"));
        assertEquals("aaaa.bbbb.cccc", i.getStringExtra("ai.aola.chat.USER_TOKEN"));
        assertNull(i.getData());
        assertNull(i.getAction());
        assertFalse("what ActivityManager logs", i.toString().contains("aaaa"));
        assertTrue((i.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
        started.clear();
        AolaChat.open(app, "my-shop", (AolaChat.Options) null);
        i = started.all().get(0);
        assertFalse(i.hasExtra("ai.aola.chat.USER_TOKEN"));
        assertNull(i.getStringExtra("ai.aola.chat.REF"));
        // A token the chat would not use is not passed on: an oversized one could fail startActivity.
        String tooLong = new String(new char[4093]).replace('\0', 'a') + ".b.c"; // 4097
        for (String invalid : new String[] {"not a token", "a.b", "", tooLong}) {
            started.clear();
            AolaChat.open(app, "my-shop", new AolaChat.Options().userToken(invalid));
            i = started.all().get(0);
            assertFalse(invalid.length() + " chars", i.hasExtra("ai.aola.chat.USER_TOKEN"));
            assertEquals("my-shop", i.getStringExtra("ai.aola.chat.SLUG"));
        }
    }

    @Test
    public void activityUsesTheTokenOnceAndNotWhenRecreated() throws Exception {
        assumeTrue("this WebView cannot override its proxy", LocalDeadEndProxy.isSupported());
        started.close();
        scenario.close();
        scenario = null;
        Context app = ApplicationProvider.getApplicationContext();
        Intent intent = new Intent(app, AolaChatActivity.class)
                .putExtra("ai.aola.chat.SLUG", "test-shop")
                .putExtra("ai.aola.chat.REF", "recreate-test")
                .putExtra("ai.aola.chat.USER_TOKEN", "aaaa.bbbb.cccc");
        final String expected = ChatAddress.build("test-shop", "recreate-test", Locale.getDefault().getLanguage());
        try (LocalDeadEndProxy proxy = new LocalDeadEndProxy();
                ActivityScenario<AolaChatActivity> s = ActivityScenario.launch(intent)) {
            final AtomicReference<String> before = new AtomicReference<>();
            s.onActivity(a -> {
                before.set(a.chatView().webView().getUrl());
                assertFalse("the activity keeps no token after first create",
                        a.getIntent().hasExtra("ai.aola.chat.USER_TOKEN"));
                assertEquals("test-shop", a.getIntent().getStringExtra("ai.aola.chat.SLUG"));
            });
            assertEquals(expected + "#id=aaaa.bbbb.cccc", before.get());

            s.recreate();
            s.onActivity(a -> {
                assertFalse(a.getIntent().hasExtra("ai.aola.chat.USER_TOKEN"));
                assertEquals(expected, a.chatView().webView().getUrl());
            });
        }
    }

    @Test
    public void activityLaunchedFromRecentsDoesNotUseTheToken() throws Exception {
        assumeTrue("this WebView cannot override its proxy", LocalDeadEndProxy.isSupported());
        started.close();
        scenario.close();
        scenario = null;
        Context app = ApplicationProvider.getApplicationContext();
        Intent intent = new Intent(app, AolaChatActivity.class)
                .putExtra("ai.aola.chat.SLUG", "test-shop")
                .putExtra("ai.aola.chat.REF", "recreate-test")
                .putExtra("ai.aola.chat.USER_TOKEN", "aaaa.bbbb.cccc")
                .addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY);
        final String expected = ChatAddress.build("test-shop", "recreate-test", Locale.getDefault().getLanguage());
        try (LocalDeadEndProxy proxy = new LocalDeadEndProxy();
                ActivityScenario<AolaChatActivity> s = ActivityScenario.launch(intent)) {
            s.onActivity(a -> {
                assertTrue("the flag reaches the activity",
                        (a.getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0);
                assertFalse("the unused token is removed too", a.getIntent().hasExtra("ai.aola.chat.USER_TOKEN"));
                assertEquals(expected, a.chatView().webView().getUrl());
            });
        }
    }
}
