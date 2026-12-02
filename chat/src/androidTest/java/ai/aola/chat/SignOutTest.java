package ai.aola.chat;

import static ai.aola.chat.TestSupport.onMain;
import static ai.aola.chat.TestSupport.sleep;
import static ai.aola.chat.TestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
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
    private static final String CHAT_ORIGIN = "https://chat.aola.ai/";
    private static final String SET_ITEM = "localStorage.setItem('aola.signout-test','1')";
    private static final String GET_ITEM = "localStorage.getItem('aola.signout-test')";
    private static final String OTHER_ORIGIN = "https://example.com/";
    /**
     * An IndexedDB database: storage that {@code WebStorage.deleteOrigin} removes and {@code
     * localStorage.clear()} does not. The scripts are ES5 for old WebViews ({@code
     * indexedDB.databases()} needs Chrome 71).
     */
    private static final String MAKE_DB = "var r=indexedDB.open('aola-signout-test');"
            + "r.onupgradeneeded=function(){r.result.createObjectStore('s')};"
            + "r.onsuccess=function(){r.result.close();done('made')};r.onerror=function(){done('error')}";
    /**
     * "1" if the database is there, "0" if not: opening one that is not there creates it (an
     * upgrade), so that one is deleted again before the answer.
     */
    private static final String COUNT_DB = "var made=false,r=indexedDB.open('aola-signout-test');"
            + "r.onupgradeneeded=function(){made=true};r.onerror=function(){done('error')};"
            + "r.onsuccess=function(){r.result.close();if(!made){done('1');return}"
            + "var d=indexedDB.deleteDatabase('aola-signout-test');d.onsuccess=function(){done('0')};"
            + "d.onerror=d.onblocked=function(){done('0, but the empty database stayed')}}";
    private static final String DELETE_DB = "var r=indexedDB.deleteDatabase('aola-signout-test');"
            + "r.onsuccess=r.onerror=r.onblocked=function(){done('deleted')}";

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
        ChatStorage.webViews = ChatStorage.SYSTEM_WEBVIEWS;
        TestSupport.destroy(view); // nothing of this test may load when a later one signs out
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

    /** The chat requests that got past the library, in order, each in full (fragment kept). */
    private List<String> chatRequests() {
        List<String> chat = new ArrayList<>();
        for (String url : sandbox.requested()) {
            if (url.startsWith(CHAT)) {
                chat.add(url);
            }
        }
        return chat;
    }

    /**
     * A WebView for an attempt to clear localStorage that never loads anything: on load it either
     * reports its renderer gone (as a crash would) or does nothing, so the attempt times out.
     */
    private static final class FailingWebView extends WebView {
        private final boolean rendererGone;
        final AtomicInteger destroyed = new AtomicInteger();

        FailingWebView(Context context, boolean rendererGone) {
            super(context);
            this.rendererGone = rendererGone;
        }

        @Override
        public void loadDataWithBaseURL(String baseUrl, String data, String mimeType, String encoding,
                String historyUrl) {
            if (rendererGone) {
                WebViewClient client = getWebViewClient();
                new Handler(Looper.getMainLooper()).post(
                        () -> client.onRenderProcessGone(this, Fakes.rendererGone(true)));
            }
        }

        @Override
        public void destroy() {
            destroyed.incrementAndGet();
            super.destroy();
        }
    }

    /**
     * Makes the first attempt to clear localStorage fail ({@code rendererGone} or by timing out)
     * and lets the next ones use a real WebView. Returns the failing WebView, once made.
     */
    private static AtomicReference<FailingWebView> failFirstClear(boolean rendererGone, AtomicInteger attempts) {
        AtomicReference<FailingWebView> failing = new AtomicReference<>();
        ChatStorage.webViews = app -> {
            if (attempts.incrementAndGet() == 1) {
                failing.set(new FailingWebView(app, rendererGone));
                return failing.get();
            }
            return new WebView(app);
        };
        return failing;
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

    /**
     * Like {@link #inPageOf}, for a script that ends later: it calls {@code done(value)}, and this
     * returns the value as a string. An uncaught error ends it at once, as {@code "uncaught: <message>"}.
     */
    private static String asyncInPageOf(String origin, String script) {
        AtomicReference<String> result = new AtomicReference<>();
        AtomicReference<WebView> web = new AtomicReference<>();
        onMain(() -> {
            WebView w = new WebView(ApplicationProvider.getApplicationContext());
            w.getSettings().setJavaScriptEnabled(true);
            w.getSettings().setDomStorageEnabled(true);
            w.setWebChromeClient(new WebChromeClient() {
                @Override
                public void onReceivedTitle(WebView v, String title) {
                    if (title != null && title.startsWith("done:")) {
                        result.compareAndSet(null, title.substring(5));
                    }
                }
            });
            web.set(w);
            String page = "<script>function done(v){document.title='done:'+v}"
                    + "window.onerror=function(m){done('uncaught: '+m)};(function(){" + script + "})()</script>";
            w.loadDataWithBaseURL(origin, page, "text/html", "utf-8", null);
        });
        try {
            waitUntil("the script ended in " + origin, 10_000, () -> result.get() != null);
        } finally {
            onMain(() -> web.get().destroy());
        }
        return result.get();
    }

    @Test
    public void signOutDeletesTheChatOriginsOtherStorageAndKeepsOtherSites() {
        try {
            assertEquals("made", asyncInPageOf(CHAT_ORIGIN, MAKE_DB));
            assertEquals("made", asyncInPageOf(OTHER_ORIGIN, MAKE_DB));
            assertEquals("the chat origin's database is there", "1", asyncInPageOf(CHAT_ORIGIN, COUNT_DB));
            onMain(() -> AolaChat.signOut(ApplicationProvider.getApplicationContext()));
            waitUntil("sign-out done", 10_000, () -> !AolaChat.isSigningOut());
            assertEquals("WebStorage.deleteOrigin removed it", "0", asyncInPageOf(CHAT_ORIGIN, COUNT_DB));
            assertEquals("another site's database stays", "1", asyncInPageOf(OTHER_ORIGIN, COUNT_DB));
        } finally {
            asyncInPageOf(CHAT_ORIGIN, DELETE_DB);
            asyncInPageOf(OTHER_ORIGIN, DELETE_DB);
        }
    }

    @Test
    public void signOutClearsTheChatOriginsStorageAndKeepsOtherSites() {
        inPageOf(CHAT_ORIGIN, SET_ITEM);
        inPageOf("https://example.com/", SET_ITEM);
        assertEquals("\"1\"", inPageOf(CHAT_ORIGIN, GET_ITEM));
        onMain(() -> AolaChat.signOut(ApplicationProvider.getApplicationContext()));
        waitUntil("sign-out done", 10_000, () -> !AolaChat.isSigningOut());
        assertEquals("null", inPageOf(CHAT_ORIGIN, GET_ITEM));
        assertEquals("\"1\"", inPageOf("https://example.com/", GET_ITEM));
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
        waitUntil("the chat was asked for again", 10_000, () -> sandbox.served(CHAT) == 2);
        // The requests are recorded with their fragment, so a reload that kept the token would show it.
        List<String> requests = chatRequests();
        assertTrue(requests.get(0), requests.get(0).endsWith("#id=" + TOKEN_A));
        String reload = requests.get(requests.size() - 1);
        assertFalse("the reload after sign-out carried a token: " + reload, reload.contains("#id="));
        waitForTitle("boot");
        assertEquals(2, sandbox.served(CHAT));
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
    public void aClearWhoseRendererIsGoneIsTriedOnceMoreWithANewWebView() {
        inPageOf(CHAT_ORIGIN, SET_ITEM);
        AtomicInteger attempts = new AtomicInteger();
        AtomicReference<FailingWebView> failing = failFirstClear(true, attempts);
        onMain(() -> AolaChat.signOut(ApplicationProvider.getApplicationContext()));
        waitUntil("sign-out done", 10_000, () -> !AolaChat.isSigningOut());
        assertEquals(2, attempts.get());
        assertEquals("the failed attempt's WebView is destroyed once", 1, failing.get().destroyed.get());
        assertEquals("null", inPageOf(CHAT_ORIGIN, GET_ITEM));
    }

    @Test
    public void aClearThatTimesOutIsTriedOnceMoreWithANewWebView() {
        inPageOf(CHAT_ORIGIN, SET_ITEM);
        AtomicInteger attempts = new AtomicInteger();
        AtomicReference<FailingWebView> failing = failFirstClear(false, attempts);
        onMain(() -> AolaChat.signOut(ApplicationProvider.getApplicationContext()));
        waitUntil("sign-out done", ChatStorage.CLEAR_TIMEOUT_MS + 10_000, () -> !AolaChat.isSigningOut());
        assertEquals(2, attempts.get());
        assertEquals("the failed attempt's WebView is destroyed once", 1, failing.get().destroyed.get());
        assertEquals("null", inPageOf(CHAT_ORIGIN, GET_ITEM));
    }

    @Test
    public void whenNoClearCanStartTheSignOutStillEndsAfterOneMoreAttempt() {
        loadWith(TOKEN_A);
        waitForTitle("boot#id=" + TOKEN_A);
        AtomicInteger attempts = new AtomicInteger();
        ChatStorage.webViews = app -> {
            attempts.incrementAndGet();
            throw new IllegalStateException("test: no WebView"); // as when the WebView is being updated
        };
        onMain(() -> AolaChat.signOut(view.getContext()));
        waitUntil("sign-out done", 10_000, () -> !AolaChat.isSigningOut());
        sleep(300); // no later attempt
        assertEquals(2, attempts.get());
        waitForTitle("boot"); // the chat still loads again, as a guest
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
