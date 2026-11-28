package ai.aola.chat;

import static ai.aola.chat.TestSupport.VALID_CARD;
import static ai.aola.chat.TestSupport.onMain;
import static ai.aola.chat.TestSupport.showAsChatPageAndWait;
import static ai.aola.chat.TestSupport.sleep;
import static ai.aola.chat.TestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Color;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * The gate lets the page act only while the visitor can really see the chat: in front, at least
 * half of it on screen and not under an opaque view, not faded out, big enough to read, and with
 * the screen on. Each case below was proved to let a page act before the gate checked it.
 */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class VisibilityGateTest {
    private static final String LINK = "https://example.com/out";

    private ActivityScenario<TestHostActivity> scenario;
    private TestHostActivity activity;
    private AolaChatView view;
    private StartedIntents started;
    private RecordingListener listener;
    private WebViewClient client;
    private long lastAction;

    @Before
    public void setUp() {
        scenario = ActivityScenario.launch(TestHostActivity.class);
        final AtomicReference<AolaChatView> ref = new AtomicReference<>();
        final AtomicReference<TestHostActivity> act = new AtomicReference<>();
        scenario.onActivity(a -> {
            AolaChatView v = new AolaChatView(a);
            a.root.addView(v, matchParent());
            ref.set(v);
            act.set(a);
        });
        view = ref.get();
        TestSupport.lastView = view;
        activity = act.get();
        waitUntil("window focus", 10_000, () -> view.hasWindowFocus());
        started = new StartedIntents();
        listener = new RecordingListener();
        listener.answer = RecordingListener.Answer.HANDLED;
        AolaChat.setOnCardTapListener(listener);
        showAsChatPageAndWait(view, "<p>chat</p>");
        client = onMain(() -> view.webView().getWebViewClient());
    }

    @After
    public void tearDown() {
        AolaChat.setOnCardTapListener(null);
        if (started != null) {
            started.close();
        }
        scenario.close();
    }

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    /** Lets the one-second window of the last action pass, so a refusal can only come from the state. */
    private void pastLastAction() {
        long wait = lastAction + ActionGate.MIN_INTERVAL_MS + 150 - SystemClock.elapsedRealtime();
        if (wait > 0) {
            sleep(wait);
        }
    }

    /** Waits for the next layout pass, so sizes and positions are those of the new state. */
    private void settle() {
        onMain(() -> activity.root.requestLayout());
        sleep(300);
        onMain(() -> { });
    }

    /** Neither a card nor a tapped link gets through. */
    private void assertCannotAct(String state) {
        settle();
        pastLastAction();
        int cards = listener.count();
        int opens = started.views().size();
        onMain(() -> {
            view.deliver(VALID_CARD);
            client.shouldOverrideUrlLoading(view.webView(), Fakes.request(LINK, true, true));
        });
        sleep(100);
        assertEquals("card got through while " + state, cards, listener.count());
        assertEquals("link opened while " + state, opens, started.views().size());
    }

    /** A card gets through (and starts a new one-second window). */
    private void assertCanAct(String state) {
        settle();
        pastLastAction();
        int cards = listener.count();
        onMain(() -> view.deliver(VALID_CARD));
        assertEquals("card refused while " + state, cards + 1, listener.count());
        lastAction = SystemClock.elapsedRealtime();
    }

    private int webViewWidth() {
        return onMain(() -> view.webView().getWidth());
    }

    private int dp(int dp) {
        return Math.round(dp * activity.getResources().getDisplayMetrics().density);
    }

    @Test
    public void visibleChatActsOncePerSecond() {
        assertCanAct("fully visible");
        int cards = listener.count();
        onMain(() -> view.deliver(VALID_CARD)); // within the same second
        assertEquals(cards, listener.count());
        assertCanAct("fully visible, a second later");
        assertEquals(0, started.views().size());
        pastLastAction();
        onMain(() -> client.shouldOverrideUrlLoading(view.webView(), Fakes.request(LINK, true, true)));
        assertEquals(1, started.views().size());
    }

    @Test
    public void offScreenChatCannotAct() {
        final int w = webViewWidth();
        // Like the page of a ViewPager next to the visible one.
        onMain(() -> view.setTranslationX(w * 3f));
        assertCannotAct("translated off screen");
        // 40 % on screen.
        onMain(() -> view.setTranslationX(w * 0.6f));
        assertCannotAct("mostly off screen");
        // 70 % on screen.
        onMain(() -> view.setTranslationX(w * 0.3f));
        assertCanAct("mostly on screen");
        onMain(() -> view.setTranslationX(0));
        assertCanAct("back on screen");
    }

    @Test
    public void fadedOutChatCannotAct() {
        onMain(() -> view.setAlpha(0f));
        assertCannotAct("alpha 0");
        onMain(() -> view.setAlpha(1f));
        onMain(() -> activity.root.setAlpha(0.3f));
        assertCannotAct("a parent at alpha 0.3");
        // 0.7 x 0.7 = 0.49: each is above one half, together they are not.
        onMain(() -> {
            activity.root.setAlpha(0.7f);
            view.setAlpha(0.7f);
        });
        assertCannotAct("alpha 0.7 inside alpha 0.7");
        onMain(() -> {
            activity.root.setAlpha(1f);
            view.setAlpha(1f);
        });
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            onMain(() -> view.setTransitionAlpha(0f)); // what a fade-out transition sets
            assertCannotAct("transition alpha 0");
            onMain(() -> view.setTransitionAlpha(1f));
        }
        onMain(() -> {
            activity.root.setAlpha(0.8f);
            view.setAlpha(0.8f);
        });
        assertCanAct("alpha 0.8 inside alpha 0.8");
    }

    @Test
    public void scrolledAwayChatCannotAct() {
        final AtomicReference<ScrollView> scroll = new AtomicReference<>();
        onMain(() -> {
            int w = activity.root.getWidth();
            int h = activity.root.getHeight();
            activity.root.removeView(view);
            ScrollView sv = new ScrollView(activity);
            LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            column.addView(new View(activity), new LinearLayout.LayoutParams(w, h * 3));
            column.addView(view, new LinearLayout.LayoutParams(w, h));
            sv.addView(column);
            activity.root.addView(sv, matchParent());
            scroll.set(sv);
        });
        waitUntil("laid out in the scroll view", 5_000, () -> view.hasWindowFocus() && view.getTop() > 0);
        assertCannotAct("scrolled out of view");
        onMain(() -> scroll.get().scrollTo(0, view.getTop() - view.getHeight() * 3 / 4)); // a quarter shows
        assertCannotAct("scrolled three quarters out of view");
        onMain(() -> scroll.get().scrollTo(0, view.getTop()));
        assertCanAct("scrolled into view");
    }

    @Test
    public void tinyChatCannotAct() {
        onMain(() -> view.setLayoutParams(new FrameLayout.LayoutParams(1, 1)));
        assertCannotAct("1 x 1 px");
        onMain(() -> view.setLayoutParams(new FrameLayout.LayoutParams(dp(60), dp(60))));
        assertCannotAct("60 x 60 dp");
        onMain(() -> view.setLayoutParams(new FrameLayout.LayoutParams(dp(220), dp(220))));
        assertCanAct("220 x 220 dp");
    }

    @Test
    public void chatUnderAnOpaqueViewOfTheSameWindowCannotAct() {
        // Like a fragment added on top of the chat, with its own background.
        final AtomicReference<View> cover = new AtomicReference<>();
        onMain(() -> {
            View c = new View(activity);
            c.setBackgroundColor(Color.WHITE);
            activity.root.addView(c, matchParent());
            cover.set(c);
        });
        assertCannotAct("covered by an opaque sibling");

        // The cover inside a container without a background (a fragment container).
        final AtomicReference<FrameLayout> container = new AtomicReference<>();
        onMain(() -> {
            activity.root.removeView(cover.get());
            FrameLayout f = new FrameLayout(activity);
            f.addView(cover.get(), matchParent());
            activity.root.addView(f, matchParent());
            container.set(f);
        });
        assertCannotAct("covered by an opaque view in a container");

        // Covering 70 % from the top: 30 % of the chat still shows.
        onMain(() -> cover.get().setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, activity.root.getHeight() * 7 / 10)));
        assertCannotAct("70 % covered");

        // A bar over 30 % of the chat leaves most of it in sight.
        onMain(() -> cover.get().setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, activity.root.getHeight() * 3 / 10)));
        assertCanAct("30 % covered");

        // A see-through cover (alpha 0.3) hides nothing.
        onMain(() -> {
            cover.get().setLayoutParams(matchParent());
            cover.get().setAlpha(0.3f);
        });
        assertCanAct("covered by a see-through view");

        // A full-size overlay without a background (holding a small button) hides nothing.
        onMain(() -> {
            cover.get().setAlpha(1f);
            cover.get().setLayoutParams(new FrameLayout.LayoutParams(dp(56), dp(56)));
        });
        assertCanAct("under a transparent overlay");

        // An opaque view drawn below the chat hides nothing.
        onMain(() -> {
            activity.root.removeView(container.get());
            container.get().removeView(cover.get());
            activity.root.addView(cover.get(), 0, matchParent());
        });
        assertCanAct("opaque view behind the chat");

        // ... unless it is raised above the chat.
        onMain(() -> cover.get().setElevation(dp(8)));
        assertCannotAct("opaque view behind the chat but raised above it");
        onMain(() -> activity.root.removeView(cover.get()));
        assertCanAct("uncovered");
    }

    @Test
    public void floodWhileCoveredKeepsTheAppResponsive() {
        // While the chat can't act, refusals don't use up the gate, so every card the page sends
        // runs the visibility checks. A page sending as fast as it can must not freeze the app.
        onMain(() -> {
            FrameLayout layer = new FrameLayout(activity);
            for (int i = 0; i < 40; i++) { // a busy screen above the chat
                View dot = new View(activity);
                dot.setBackgroundColor(Color.RED);
                layer.addView(dot, new FrameLayout.LayoutParams(dp(8), dp(8)));
            }
            View cover = new View(activity);
            cover.setBackgroundColor(Color.WHITE);
            layer.addView(cover, matchParent());
            activity.root.addView(layer, matchParent());
        });
        settle();
        showAsChatPageAndWait(view, "<script>var card=" + TestSupport.VALID_CARD_JS + ";"
                + "setTimeout(function(){var s=Date.now();while(Date.now()-s<4000){"
                + "for(var i=0;i<200;i++){AolaAndroid.postMessage(card);}}document.title='flood-done';},200);</script>");
        sleep(600);
        long worst = 0;
        for (int i = 0; i < 12; i++) {
            long t0 = SystemClock.elapsedRealtime();
            onMain(() -> { });
            worst = Math.max(worst, SystemClock.elapsedRealtime() - t0);
            sleep(150);
        }
        waitUntil("flood done", 20_000, () -> "flood-done".equals(view.webView().getTitle()));
        assertTrue("main thread blocked for " + worst + " ms", worst < 500);
        assertEquals("a card got through while covered", 0, listener.count());
    }

    @Test
    public void nothingActsWhileTheScreenIsOff() throws Exception {
        assertCanAct("screen on");
        UiAutomation ui = TestSupport.instrumentation().getUiAutomation();
        final PowerManager power = (PowerManager) activity.getSystemService(Context.POWER_SERVICE);
        try {
            shell(ui, "input keyevent KEYCODE_SLEEP");
            waitUntil("screen off", 5_000, () -> !power.isInteractive());
            sleep(500);
            pastLastAction();
            int cards = listener.count();
            int opens = started.views().size();
            onMain(() -> {
                view.deliver(VALID_CARD);
                client.shouldOverrideUrlLoading(view.webView(), Fakes.request(LINK, true, true));
            });
            sleep(100);
            assertFalse("the screen came back on during the test", power.isInteractive());
            assertEquals("card got through with the screen off", cards, listener.count());
            assertEquals("link opened with the screen off", opens, started.views().size());
        } finally {
            shell(ui, "input keyevent KEYCODE_WAKEUP");
            shell(ui, "wm dismiss-keyguard");
        }
        waitUntil("screen on", 5_000, power::isInteractive);
        waitUntil("window focus back", 10_000, () -> view.hasWindowFocus());
        assertCanAct("screen on again");
    }

    private static String shell(UiAutomation ui, String command) throws IOException {
        ParcelFileDescriptor pfd = ui.executeShellCommand(command);
        StringBuilder out = new StringBuilder();
        try (FileInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
            byte[] buf = new byte[1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.append(new String(buf, 0, n, "UTF-8"));
            }
        }
        return out.toString();
    }
}
