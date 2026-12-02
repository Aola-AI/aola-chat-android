package ai.aola.chat;

import static ai.aola.chat.TestSupport.onMain;
import static ai.aola.chat.TestSupport.sleep;
import static ai.aola.chat.TestSupport.sleepPastThrottle;
import static ai.aola.chat.TestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * An app that switches the view from one business's chat to another's: the first business's page
 * keeps running until the second one arrives, and must not be able to act, be tapped, or come back.
 * Pages come from memory; nothing leaves the device.
 */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class SlugSwitchTest {
    private static final String LANG = Locale.getDefault().getLanguage();
    private static final String SHOP_A = ChatAddress.build("shop-a", null, LANG);
    private static final String SHOP_B = ChatAddress.build("shop-b", null, LANG);
    private static final String RENAMED = ChatAddress.build("shop-b-renamed", null, LANG);
    private static final String SHOP_C = ChatAddress.build("shop-c", null, LANG);

    private ActivityScenario<TestHostActivity> scenario;
    private TestHostActivity activity;
    private AolaChatView view;
    /** A second view a test made, destroyed with the first. */
    private AolaChatView detachedView;
    private StartedIntents started;
    private RecordingListener listener;
    private Sandbox sandbox;

    @Before
    public void setUp() {
        scenario = ActivityScenario.launch(TestHostActivity.class);
        final AtomicReference<AolaChatView> ref = new AtomicReference<>();
        final AtomicReference<TestHostActivity> act = new AtomicReference<>();
        scenario.onActivity(a -> {
            AolaChatView v = new AolaChatView(a);
            a.root.addView(v, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ref.set(v);
            act.set(a);
        });
        view = ref.get();
        activity = act.get();
        TestSupport.lastView = view;
        waitUntil("window focus", 10_000, () -> view.hasWindowFocus());
        started = new StartedIntents();
        listener = new RecordingListener();
        listener.answer = RecordingListener.Answer.HANDLED;
        AolaChat.setOnCardTapListener(listener);
        sandbox = onMain(() -> Sandbox.install(view));
    }

    @After
    public void tearDown() {
        AolaChat.setOnCardTapListener(null);
        TestSupport.destroy(view, detachedView); // so no later sign-out reaches them
        if (started != null) {
            started.close();
        }
        scenario.close();
    }

    /** A page script that sends a card for {@code itemId} every {@code ms}. */
    private static String cardsEvery(int ms, String itemId) {
        return "<script>setInterval(function(){AolaAndroid.postMessage(JSON.stringify({type:'aola:open',"
                + "url:'https://example.com/" + itemId + "',item_id:'" + itemId + "',kind:'event'}));}," + ms + ");</script>";
    }

    private int cardsFrom(String itemId) {
        int n = 0;
        for (AolaCard c : listener.cards()) {
            if (itemId.equals(c.getItemId())) {
                n++;
            }
        }
        return n;
    }

    private boolean shows(String address, String title) {
        return shows(view, address, title);
    }

    private static boolean shows(AolaChatView v, String address, String title) {
        WebView w = v.webView();
        return address.equals(w.getUrl()) && title.equals(w.getTitle()) && w.getVisibility() == View.VISIBLE
                && !v.isSwitching();
    }

    /** Fails if the old chat (title starting with "A") is ever visible during {@code ms}. */
    private void assertOldChatNeverShownFor(long ms) {
        long end = android.os.SystemClock.elapsedRealtime() + ms;
        while (android.os.SystemClock.elapsedRealtime() < end) {
            onMain(() -> {
                WebView w = view.webView();
                assertFalse("A is shown: " + w.getUrl() + " title=" + w.getTitle(), w.getVisibility() == View.VISIBLE
                        && w.getTitle() != null && w.getTitle().startsWith("A"));
            });
            sleep(100);
        }
    }

    @Test
    public void oldPageFakingANavigationCannotEndTheSwitch() {
        // Same-document navigations fire onPageFinished without a new page, and replaceState gives
        // the old page any chat address (a made-up one, or the new chat's own) without loading it.
        // The loop runs all the time; it changes nothing while no switch is on its way.
        sandbox.serve(SHOP_A, "<title>A</title>" + cardsEvery(100, "from-a") + "<script>var n=0;"
                + "setInterval(function(){history.replaceState(null,'',(n++%2)?'/c/zzz-made-up':'/c/shop-b');"
                + "location.hash='x'+Date.now();},200);</script>");
        sandbox.serve(SHOP_B, "<title>B</title>" + cardsEvery(300, "from-b")).hold(SHOP_B, 6_000);

        onMain(() -> view.load("shop-a"));
        waitUntil("A acts", 10_000, () -> cardsFrom("from-a") >= 1);
        sleepPastThrottle();
        final int fromA = cardsFrom("from-a");
        onMain(() -> view.load("shop-b"));
        assertOldChatNeverShownFor(1_000);
        // What a fragment change of the old page reports, even with the new chat's address.
        onMain(() -> {
            WebViewClient c = view.webView().getWebViewClient();
            c.onPageFinished(view.webView(), SHOP_B + "#x");
            c.onPageFinished(view.webView(), SHOP_B);
            assertTrue("a finished load that started no new page ended the switch", view.isSwitching());
        });
        assertOldChatNeverShownFor(4_000);
        assertEquals("A's cards reached the app after the switch", fromA, cardsFrom("from-a"));

        waitUntil("B shown", 15_000, () -> shows(SHOP_B, "B"));
        waitUntil("B acts", 5_000, () -> cardsFrom("from-b") >= 1);
        assertEquals("A's cards reached the app after the switch", fromA, cardsFrom("from-a"));
        assertTrue(started.all().isEmpty());
    }

    @Test
    public void serverRedirectToARenamedChatStillEndsTheSwitch() {
        sandbox.serve(SHOP_A, "<title>A</title>");
        sandbox.serve(SHOP_B, "<title>B</title>").hold(SHOP_B, 4_000);
        sandbox.serve(RENAMED, "<title>R</title>");
        onMain(() -> view.load("shop-a"));
        waitUntil("A shown", 10_000, () -> shows(SHOP_A, "A"));
        onMain(() -> view.load("shop-b"));
        waitUntil("B asked for", 10_000, () -> sandbox.served(SHOP_B) == 1);
        onMain(() -> {
            WebView w = view.webView();
            // The server answers B with a redirect to the chat's new slug: the WebView reports it...
            assertFalse(w.getWebViewClient().shouldOverrideUrlLoading(w, Fakes.request(RENAMED, true, false, true)));
            // ... and follows it. (Test-only stand-in: an intercepted answer can't redirect.)
            w.loadUrl(RENAMED);
        });
        waitUntil("renamed chat shown", 10_000, () -> shows(RENAMED, "R"));
        onMain(() -> assertFalse(view.webView().canGoBack()));
    }

    @Test
    public void anotherChatWithoutARedirectDoesNotEndTheSwitchAndARepeatLoadRetries() {
        final AtomicLong now = useFakeClock();
        sandbox.serve(SHOP_A, "<title>A</title>");
        sandbox.serve(SHOP_B, "<title>B</title>").hold(SHOP_B, 3_000);
        sandbox.serve(SHOP_C, "<title>C</title>");
        onMain(() -> view.load("shop-a"));
        waitUntil("A shown", 10_000, () -> shows(SHOP_A, "A"));
        onMain(() -> view.load("shop-b"));
        waitUntil("B asked for", 10_000, () -> sandbox.served(SHOP_B) == 1);
        // Another chat's page commits in its place (test-only: as if the old page had got a
        // navigation through on an old WebView). It cancels B's load and must not be shown.
        onMain(() -> view.webView().loadUrl(SHOP_C));
        waitUntil("C loaded", 10_000, () -> "C".equals(view.webView().getTitle()));
        sleep(1_500);
        onMain(() -> {
            assertTrue(view.webView().getVisibility() != View.VISIBLE);
            assertTrue(view.isSwitching());
        });
        sandbox.hold(SHOP_B, 0);
        // Asked for again within 10 seconds, B is taken to be still on its way: nothing changes.
        now.addAndGet(AolaChatView.STALE_SWITCH_MS - 1);
        onMain(() -> view.load("shop-b"));
        sleep(1_000);
        assertEquals(1, sandbox.served(SHOP_B));
        onMain(() -> assertTrue(view.isSwitching()));
        // 10 seconds after the switch started, the app asks for B again: the load is retried.
        now.addAndGet(1);
        onMain(() -> view.load("shop-b"));
        waitUntil("B shown", 10_000, () -> shows(SHOP_B, "B"));
        assertEquals(2, sandbox.served(SHOP_B));
    }

    @Test
    public void repeatLoadsOfTheChatOnItsWayDoNotRestartIt() {
        // An app that calls load() from onResume, or from Compose's update, calls it again and
        // again while the chat loads. The load must go on, and the chat must show.
        sandbox.serve(SHOP_A, "<title>A</title>").hold(SHOP_A, 4_000);
        onMain(() -> view.load("shop-a"));
        long end = SystemClock.elapsedRealtime() + 15_000;
        while (!onMain(() -> shows(SHOP_A, "A")) && SystemClock.elapsedRealtime() < end) {
            onMain(() -> view.load("shop-a"));
            sleep(100);
        }
        assertTrue("A never showed while load() was called every 100 ms", onMain(() -> shows(SHOP_A, "A")));
        assertEquals("A's load was started again", 1, sandbox.served(SHOP_A));
        // Once it shows, a repeat load() keeps the conversation as it is.
        onMain(() -> view.load("shop-a"));
        sleep(500);
        assertEquals(1, sandbox.served(SHOP_A));
        onMain(() -> assertTrue(shows(SHOP_A, "A")));
    }

    @Test
    public void repeatLoadAfterAFailedLoadRetries() {
        sandbox.fail(SHOP_A);
        onMain(() -> view.load("shop-a"));
        waitUntil("retry offered", 10_000, () -> view.isShowingRetry());
        sandbox.serve(SHOP_A, "<title>A</title>");
        onMain(() -> view.load("shop-a"));
        waitUntil("A shown", 10_000, () -> shows(SHOP_A, "A"));
        assertEquals(2, sandbox.served(SHOP_A));
    }

    @Test
    public void aChatLoadDroppedWithoutAnErrorOffersARetry() {
        // A server redirect the library refuses, or a "204 No Content", drops the chat's load
        // without an error: nothing commits, and WebView reports no failure.
        sandbox.serve(SHOP_A, "<title>A</title>" + cardsEvery(200, "from-a"));
        sandbox.noContent(SHOP_B);
        onMain(() -> view.load("shop-a"));
        waitUntil("A shown", 10_000, () -> shows(SHOP_A, "A"));
        onMain(() -> view.load("shop-b"));
        waitUntil("B asked for", 10_000, () -> sandbox.served(SHOP_B) == 1);
        final int fromA = cardsFrom("from-a");
        waitUntil("retry offered", AolaChatView.STALE_SWITCH_MS + 5_000, () -> view.isShowingRetry());
        onMain(() -> {
            assertTrue("nothing shows behind the retry", view.webView().getVisibility() != View.VISIBLE);
            assertTrue(view.isSwitching());
        });
        assertEquals("A came back and acted", fromA, cardsFrom("from-a"));

        sandbox.serve(SHOP_B, "<title>B</title>");
        onMain(() -> assertTrue(view.retryView().performClick()));
        waitUntil("B shown", 10_000, () -> shows(SHOP_B, "B") && !view.isShowingRetry());
        assertEquals(2, sandbox.served(SHOP_B));
    }

    @Test
    public void aSlowChatStillShowsAfterTheRetryIsOffered() {
        // After 10 seconds the retry is offered, but the load goes on: a slow network still wins.
        sandbox.serve(SHOP_A, "<title>A</title>").hold(SHOP_A, AolaChatView.STALE_SWITCH_MS + 3_000);
        onMain(() -> view.load("shop-a"));
        waitUntil("retry offered", AolaChatView.STALE_SWITCH_MS + 2_500, () -> view.isShowingRetry());
        onMain(() -> assertTrue(view.webView().getVisibility() != View.VISIBLE));
        waitUntil("A shown", 10_000, () -> shows(SHOP_A, "A") && !view.isShowingRetry());
        assertEquals("the load was started again", 1, sandbox.served(SHOP_A));
    }

    @Test
    public void twoSwitchesInOneTaskStillClearTheOldPageFirst() {
        // While A's document is alive, its script changes the fragment every 50 ms, and WebView
        // reports each change in onPageFinished with A's address.
        sandbox.serve(SHOP_A, "<title>A</title><script>"
                + "setInterval(function(){location.hash='a'+Date.now();},50);</script>");
        sandbox.serve(SHOP_B, "<title>B</title>");
        sandbox.serve(SHOP_C, "<title>C</title>").hold(SHOP_C, 3_000);
        onMain(() -> view.load("shop-a"));
        waitUntil("A shown", 10_000, () -> "A".equals(view.webView().getTitle())
                && view.webView().getVisibility() == View.VISIBLE && !view.isSwitching());
        waitUntil("A's script runs", 5_000, () -> finishedOn("shop-a", 0) >= 3);

        onMain(() -> {
            view.load("shop-b");
            view.load("shop-c"); // in the same main-thread task, before anything has committed
        });
        waitUntil("C asked for", 10_000, () -> sandbox.served(SHOP_C) == 1);
        final int mark = sandbox.finished().size();
        sleep(2_000); // C is held: its load is still on its way
        assertEquals("the old page's script still ran while C loaded: " + sandbox.finished().subList(mark,
                sandbox.finished().size()), 0, finishedOn("shop-a", mark));
        waitUntil("C shown", 10_000, () -> shows(SHOP_C, "C"));
        assertEquals("B was asked for although C replaced it at once", 0, sandbox.served(SHOP_B));
        assertEquals(0, finishedOn("shop-a", mark));
    }

    /** How many onPageFinished calls from index {@code from} on were for a page of {@code slug}. */
    private int finishedOn(String slug, int from) {
        List<String> all = sandbox.finished();
        int n = 0;
        for (int i = from; i < all.size(); i++) {
            if (slug.equals(LinkPolicy.chatSlug(all.get(i).replaceFirst("#.*$", "")))) {
                n++;
            }
        }
        return n;
    }

    /** Makes the view time its switches by a clock the test moves; returns that clock's now. */
    private AtomicLong useFakeClock() {
        final AtomicLong now = new AtomicLong(SystemClock.elapsedRealtime());
        onMain(() -> view.clock = now::get);
        return now;
    }

    @Test
    public void chatLoadedBeforeItIsAttachedShowsOnceAttached() {
        // AolaChatActivity calls load() in onCreate, before its view is in the window.
        final AolaChatView detached = onMain(() -> new AolaChatView(activity));
        detachedView = detached;
        TestSupport.lastView = detached;
        final Sandbox s = onMain(() -> Sandbox.install(detached));
        s.serve(SHOP_A, "<title>A</title>");
        onMain(() -> detached.load("shop-a"));
        sleep(1_500);
        onMain(() -> {
            activity.root.removeView(view);
            activity.root.addView(detached, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        });
        waitUntil("shown once attached", 10_000, () -> shows(detached, SHOP_A, "A") && detached.hasWindowFocus());
        onMain(() -> detached.deliver(TestSupport.VALID_CARD));
        assertEquals(1, listener.count());
    }

    @Test
    public void oldPageCannotActWhileTheNextChatLoads() {
        sandbox.serve(SHOP_A, "<title>A</title>" + cardsEvery(100, "from-a"));
        sandbox.serve(SHOP_B, "<title>B</title>" + cardsEvery(300, "from-b")).hold(SHOP_B, 3_000);

        onMain(() -> view.load("shop-a"));
        waitUntil("A acts", 10_000, () -> cardsFrom("from-a") >= 1);
        sleepPastThrottle();
        final int fromA = cardsFrom("from-a");

        onMain(() -> view.load("shop-b"));
        sleep(2_000); // B is still on its way; A's script keeps posting
        assertEquals("A's cards reached the app after the switch", fromA, cardsFrom("from-a"));
        onMain(() -> {
            assertTrue("A is hidden until B arrives", view.webView().getVisibility() != View.VISIBLE);
            // While B is on its way, the old page may not navigate the main frame at all, not even
            // to its own chat; only B's own load (and its redirects) may go on.
            WebViewClient c = view.webView().getWebViewClient();
            assertTrue(c.shouldOverrideUrlLoading(view.webView(),
                    Fakes.request("https://chat.aola.ai/c/shop-a?again=1", true, false)));
            assertTrue(c.shouldOverrideUrlLoading(view.webView(),
                    Fakes.request("https://chat.aola.ai/c/shop-c", true, false)));
            // WebView doesn't ask about the library's own loads, so a navigation to B's exact
            // address or to the empty page that it does ask about was started by a page: refused.
            for (boolean tapped : new boolean[] {false, true}) {
                assertTrue("a page's own navigation to B", c.shouldOverrideUrlLoading(view.webView(),
                        Fakes.request(SHOP_B, true, tapped)));
                assertTrue("a page's own navigation to the empty page", c.shouldOverrideUrlLoading(view.webView(),
                        Fakes.request("about:blank", true, tapped)));
            }
            // A server redirect of B's load goes on, but only to a chat page.
            assertTrue(c.shouldOverrideUrlLoading(view.webView(),
                    Fakes.request("https://example.com/", true, false, true)));
            assertFalse(c.shouldOverrideUrlLoading(view.webView(),
                    Fakes.request("https://chat.aola.ai/c/shop-b-renamed", true, false, true)));
        });

        waitUntil("B shown", 10_000, () -> shows(SHOP_B, "B"));
        waitUntil("B acts", 5_000, () -> cardsFrom("from-b") >= 1);
        assertEquals("A's cards reached the app after the switch", fromA, cardsFrom("from-a"));
        assertTrue(started.all().isEmpty());
    }

    @Test
    public void oldPageThatFightsTheSwitchStaysHiddenAndSilent() {
        // On an old WebView, A could cancel the switch (window.stop()) or put itself back by
        // navigating to its own chat. A must never be shown or act, and B must still arrive.
        sandbox.serve(SHOP_A, "<title>A</title>" + cardsEvery(100, "from-a") + "<script>"
                + "setInterval(function(){try{window.stop();}catch(e){}},20);"
                + "var n=0;document.addEventListener('visibilitychange',function(){"
                + "if(document.visibilityState==='hidden'){setInterval(function(){"
                + "location.replace('https://chat.aola.ai/c/shop-a?app=1&r='+(n++));},100);}});</script>");
        sandbox.serve(SHOP_B, "<title>B</title>").hold(SHOP_B, 3_000);

        onMain(() -> view.load("shop-a"));
        waitUntil("A acts", 10_000, () -> cardsFrom("from-a") >= 1);
        sleepPastThrottle();
        final int fromA = cardsFrom("from-a");
        onMain(() -> view.load("shop-b"));
        for (int i = 0; i < 10; i++) {
            sleep(500);
            onMain(() -> {
                WebView w = view.webView();
                assertFalse("A is shown again: " + w.getUrl(), w.getVisibility() == View.VISIBLE && "A".equals(w.getTitle()));
            });
        }
        assertEquals("A's cards reached the app after the switch", fromA, cardsFrom("from-a"));
        // A is replaced by an empty page before B is asked for, so it can't cancel B's load.
        waitUntil("B shown", 10_000, () -> shows(SHOP_B, "B"));
        assertEquals("A's cards reached the app after the switch", fromA, cardsFrom("from-a"));
        assertTrue(started.all().isEmpty());
    }

    @Test
    public void historyBackAfterTheSwitchDoesNotBringTheOldChatBack() {
        sandbox.serve(SHOP_A, "<title>A</title>" + cardsEvery(200, "from-a"));
        sandbox.serve(SHOP_B, "<title>B</title><script>"
                + "setTimeout(function(){history.back();},1500);"
                + "setTimeout(function(){history.go(-1);},2500);</script>");

        onMain(() -> view.load("shop-a"));
        waitUntil("A shown", 10_000, () -> shows(SHOP_A, "A"));
        waitUntil("A acts", 5_000, () -> cardsFrom("from-a") >= 1);
        onMain(() -> view.load("shop-b"));
        waitUntil("B shown", 10_000, () -> shows(SHOP_B, "B"));
        final int fromA = cardsFrom("from-a");

        sleep(4_000); // B's script has tried to go back twice
        onMain(() -> {
            assertEquals(SHOP_B, view.webView().getUrl());
            assertEquals("B", view.webView().getTitle());
            assertFalse(view.webView().canGoBack());
        });
        assertEquals("A came back and acted", fromA, cardsFrom("from-a"));
        assertEquals("A was loaded once", 1, sandbox.served(SHOP_A));
    }
}
