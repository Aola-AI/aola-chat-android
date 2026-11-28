package ai.aola.chat;

import static ai.aola.chat.TestSupport.onMain;
import static ai.aola.chat.TestSupport.sleep;
import static ai.aola.chat.TestSupport.sleepPastThrottle;
import static ai.aola.chat.TestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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

    private ActivityScenario<TestHostActivity> scenario;
    private AolaChatView view;
    private StartedIntents started;
    private RecordingListener listener;
    private Sandbox sandbox;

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
        listener.answer = RecordingListener.Answer.HANDLED;
        AolaChat.setOnCardTapListener(listener);
        sandbox = onMain(() -> Sandbox.install(view));
    }

    @After
    public void tearDown() {
        AolaChat.setOnCardTapListener(null);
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
        WebView w = view.webView();
        return address.equals(w.getUrl()) && title.equals(w.getTitle()) && w.getVisibility() == View.VISIBLE;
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
        // navigating to its own chat. Whether or not B then arrives, A must never be shown or act.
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
