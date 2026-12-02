package ai.aola.chat;

import static ai.aola.chat.TestSupport.onMain;
import static ai.aola.chat.TestSupport.sleep;
import static ai.aola.chat.TestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Sign-out: open chats are dropped, chat.aola.ai's storage is cleared, and the chats load again as guests. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class SignOutTest {
    private static final String CHAT = ChatAddress.build("test-shop", null, Locale.getDefault().getLanguage());
    private static final String TOKEN_A = "aaaa.bbbb.cccc", TOKEN_B = "dddd.eeee.ffff";
    /** Shows the hash the page booted with, then drops it from the address as the real frame does (C9). */
    private static final String PAGE = "<script>document.title='boot'+location.hash;"
            + "history.replaceState(null,'',location.pathname+location.search)</script>";

    private ActivityScenario<TestHostActivity> scenario;
    private AolaChatView view;
    private StartedIntents started;
    private Sandbox sandbox;
    private final List<HeldWiper> held = new CopyOnWriteArrayList<>();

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
        sandbox = onMain(() -> Sandbox.install(view));
        sandbox.serve(CHAT, PAGE);
    }

    @After
    public void tearDown() {
        AolaChat.wiper = ChatStorage.SYSTEM;
        onMain(() -> view.destroy()); // nothing of this test may load when a later one signs out
        for (HeldWiper h : held) {
            Runnable done = h.done;
            if (done != null) {
                onMain(done); // a sign-out a failed test left running; extra calls are ignored
            }
        }
        if (started != null) {
            started.close();
        }
        scenario.close();
    }

    private void loadWith(String token) {
        onMain(() -> view.load("test-shop", new AolaChat.Options().userToken(token)));
    }

    private void waitForTitle(String title) {
        waitUntil("the page booted with the expected hash", 10_000, () -> title.equals(view.webView().getTitle())
                && view.webView().getVisibility() == View.VISIBLE && !view.isSwitching());
    }

    /** A wiper that records how it was called and never finishes by itself. */
    private final class HeldWiper implements ChatStorage.Wiper {
        private final Runnable atWipe;
        volatile Context context;
        volatile boolean onMainThread;
        volatile Runnable done;

        HeldWiper() {
            this(null);
        }

        /** {@code atWipe} runs inside {@link #wipe}, on the thread the library calls it on. */
        HeldWiper(Runnable atWipe) {
            this.atWipe = atWipe;
            held.add(this);
        }

        @Override
        public void wipe(Context appContext, Runnable done) {
            context = appContext;
            onMainThread = Looper.myLooper() == Looper.getMainLooper();
            if (atWipe != null) {
                atWipe.run();
            }
            this.done = done; // last: the tests wait for it
        }
    }

    /**
     * Runs {@code script} in a document of {@code origin} in a plain WebView of this app (same
     * storage as the chat's) and returns its JSON result, for example {@code "\"1\""} or {@code
     * "null"}.
     */
    private static String inPageOf(String origin, String script) {
        AtomicReference<String> result = new AtomicReference<>();
        AtomicReference<WebView> web = new AtomicReference<>();
        onMain(() -> {
            WebView w = new WebView(ApplicationProvider.getApplicationContext());
            w.getSettings().setJavaScriptEnabled(true);
            w.getSettings().setDomStorageEnabled(true);
            w.setWebViewClient(new WebViewClient() {
                private boolean ran;

                @Override
                public void onPageFinished(WebView v, String url) {
                    if (!ran) {
                        ran = true;
                        v.evaluateJavascript(script, result::set);
                    }
                }
            });
            web.set(w);
            w.loadDataWithBaseURL(origin, "<p></p>", "text/html", "utf-8", null);
        });
        try {
            waitUntil("the script ran in " + origin, 10_000, () -> result.get() != null);
        } finally {
            onMain(() -> web.get().destroy());
        }
        return result.get();
    }

    @Test
    public void signOutClearsTheChatOriginsStorageAndKeepsOtherSites() {
        String key = "localStorage.getItem('aola.signout-test')";
        inPageOf("https://chat.aola.ai/", "localStorage.setItem('aola.signout-test','1')");
        inPageOf("https://example.com/", "localStorage.setItem('aola.signout-test','1')");
        assertEquals("\"1\"", inPageOf("https://chat.aola.ai/", key));
        onMain(() -> AolaChat.signOut(ApplicationProvider.getApplicationContext()));
        waitUntil("sign-out done", 10_000, () -> !AolaChat.isSigningOut());
        assertEquals("null", inPageOf("https://chat.aola.ai/", key));
        assertEquals("\"1\"", inPageOf("https://example.com/", key));
        inPageOf("https://example.com/", "localStorage.removeItem('aola.signout-test')");
    }

    @Test
    public void aLiveChatIsDroppedBeforeTheWipeAndLoadsAgainAsAGuest() {
        loadWith(TOKEN_A);
        waitForTitle("boot#id=" + TOKEN_A);
        AtomicReference<String> urlAtWipe = new AtomicReference<>();
        AtomicReference<String> titleAtWipe = new AtomicReference<>();
        HeldWiper held = new HeldWiper(() -> {
            urlAtWipe.set(view.webView().getUrl());
            titleAtWipe.set(view.webView().getTitle());
        });
        AolaChat.wiper = held;
        onMain(() -> AolaChat.signOut(view.getContext()));
        waitUntil("wipe started", 5_000, () -> held.done != null);
        // getTitle() is the committed page's: the signed-in page must be gone, not only on its way out.
        assertFalse("the signed-in page was still there when the wipe started: " + titleAtWipe.get(),
                String.valueOf(titleAtWipe.get()).startsWith("boot"));
        assertEquals("about:blank", urlAtWipe.get());
        sleep(500);
        onMain(() -> assertEquals(View.INVISIBLE, view.webView().getVisibility()));
        assertEquals("nothing loads during the wipe", 1, sandbox.served(CHAT));
        onMain(held.done);
        waitForTitle("boot");
        assertEquals(2, sandbox.served(CHAT));
        assertFalse(onMain(() -> view.webView().getUrl()).contains("#"));
    }

    @Test
    public void aChatAskedForDuringSignOutWaitsForIt() {
        HeldWiper held = new HeldWiper();
        AolaChat.wiper = held;
        onMain(() -> AolaChat.signOut(ApplicationProvider.getApplicationContext()));
        waitUntil("wipe started", 5_000, () -> held.done != null);
        loadWith(TOKEN_B);
        sleep(1000);
        assertEquals(0, sandbox.served(CHAT));
        onMain(held.done);
        waitForTitle("boot#id=" + TOKEN_B);
    }

    @Test
    public void signOutFromAnotherThreadRunsOnTheMainThreadWithTheAppContext() {
        HeldWiper held = new HeldWiper();
        AolaChat.wiper = held;
        AolaChat.signOut(view.getContext()); // the test thread, an Activity context
        waitUntil("wipe started", 5_000, () -> held.done != null);
        assertTrue(held.onMainThread);
        assertSame(ApplicationProvider.getApplicationContext(), held.context);
        onMain(held.done);
    }

    @Test
    public void overlappingSignOutsReloadTheChatOnlyAfterTheLastOne() {
        loadWith(TOKEN_A);
        waitForTitle("boot#id=" + TOKEN_A);
        HeldWiper first = new HeldWiper();
        AolaChat.wiper = first;
        onMain(() -> AolaChat.signOut(view.getContext()));
        waitUntil("first wipe started", 5_000, () -> first.done != null);
        HeldWiper second = new HeldWiper();
        AolaChat.wiper = second;
        onMain(() -> AolaChat.signOut(view.getContext()));
        waitUntil("second wipe started", 5_000, () -> second.done != null);
        onMain(first.done);
        onMain(first.done); // a second call is ignored: it must not end the other sign-out
        sleep(500);
        assertTrue(onMain(AolaChat::isSigningOut));
        assertEquals("nothing loads until every sign-out is done", 1, sandbox.served(CHAT));
        onMain(second.done);
        waitForTitle("boot");
        assertEquals(2, sandbox.served(CHAT));
    }
}
