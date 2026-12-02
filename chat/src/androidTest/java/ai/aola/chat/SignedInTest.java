package ai.aola.chat;

import static ai.aola.chat.TestSupport.onMain;
import static ai.aola.chat.TestSupport.sleep;
import static ai.aola.chat.TestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.view.View;
import android.view.ViewGroup;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** A signed-in customer: the token goes to the page in the address fragment, and a new one is a new document. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class SignedInTest {
    private static final String CHAT = ChatAddress.build("test-shop", null, Locale.getDefault().getLanguage());
    private static final String TOKEN_A = "aaaa.bbbb.cccc", TOKEN_B = "dddd.eeee.ffff";
    /** Shows the hash the page booted with, then drops it from the address as the real frame does (C9). */
    private static final String PAGE = "<script>document.title='boot'+location.hash;"
            + "history.replaceState(null,'',location.pathname+location.search)</script>";

    private ActivityScenario<TestHostActivity> scenario;
    private AolaChatView view;
    private StartedIntents started;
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
        sandbox = onMain(() -> Sandbox.install(view));
        sandbox.serve(CHAT, PAGE);
    }

    @After
    public void tearDown() {
        TestSupport.destroy(view); // so no later sign-out reaches it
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

    @Test
    public void tokenReachesThePageInTheFragmentNeverInARequestPathOrQuery() {
        loadWith(TOKEN_A);
        waitForTitle("boot#id=" + TOKEN_A); // the page read it from location.hash
        assertFalse(sandbox.requested().isEmpty());
        for (String url : sandbox.requested()) {
            // shouldInterceptRequest reports the fragment too; the path and query, the part of the
            // address a request carries, must not hold the token.
            int hash = url.indexOf('#');
            String pathAndQuery = hash >= 0 ? url.substring(0, hash) : url;
            assertFalse("the token is in a request's path or query: " + url, pathAndQuery.contains(TOKEN_A));
        }
    }

    @Test
    public void newTokenOnTheShownChatLoadsANewDocument() {
        loadWith(TOKEN_A);
        waitForTitle("boot#id=" + TOKEN_A);
        loadWith(TOKEN_B);
        waitForTitle("boot#id=" + TOKEN_B);
        assertEquals(2, sandbox.served(CHAT));
    }

    @Test
    public void sameTokenAgainChangesNothing() {
        loadWith(TOKEN_A);
        waitForTitle("boot#id=" + TOKEN_A);
        loadWith(TOKEN_A);
        sleep(1000);
        assertEquals(1, sandbox.served(CHAT));
        assertEquals("boot#id=" + TOKEN_A, onMain(() -> view.webView().getTitle()));
    }

    @Test
    public void signingInAndOutOfTheShownChatEachLoadsANewDocument() {
        onMain(() -> view.load("test-shop"));
        waitForTitle("boot");
        loadWith(TOKEN_A);
        waitForTitle("boot#id=" + TOKEN_A);
        onMain(() -> view.load("test-shop"));
        waitForTitle("boot");
        assertEquals(3, sandbox.served(CHAT));
    }

    @Test
    public void nullOptionsOrAnInvalidTokenOpenTheChatWithoutAToken() {
        onMain(() -> view.load("test-shop", (AolaChat.Options) null));
        waitForTitle("boot");
        loadWith("not a token");
        sleep(1000);
        assertEquals(1, sandbox.served(CHAT));
    }
}
