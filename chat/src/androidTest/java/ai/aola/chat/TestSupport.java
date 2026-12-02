package ai.aola.chat;

import static org.junit.Assert.fail;

import android.app.Instrumentation;
import android.os.SystemClock;
import android.webkit.WebView;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

/** Small helpers shared by the instrumented tests. */
final class TestSupport {
    static final String CHAT = "https://chat.aola.ai/c/test-shop";
    static final String CARD_URL = "https://example.com/e/1";
    static final String VALID_CARD =
            "{\"type\":\"aola:open\",\"url\":\"" + CARD_URL + "\",\"item_id\":\"a1b2c3d4\",\"kind\":\"event\"}";
    /** The same card as a JavaScript expression, for test pages. */
    static final String VALID_CARD_JS =
            "JSON.stringify({type:'aola:open',url:'" + CARD_URL + "',item_id:'a1b2c3d4',kind:'event'})";

    /** The view under test, named in timeout messages. */
    static volatile AolaChatView lastView;

    private TestSupport() {}

    static Instrumentation instrumentation() {
        return InstrumentationRegistry.getInstrumentation();
    }

    static void onMain(Runnable r) {
        instrumentation().runOnMainSync(r);
    }

    static <T> T onMain(final Callable<T> c) {
        final AtomicReference<T> out = new AtomicReference<>();
        final AtomicReference<Exception> err = new AtomicReference<>();
        instrumentation().runOnMainSync(() -> {
            try {
                out.set(c.call());
            } catch (Exception e) {
                err.set(e);
            }
        });
        if (err.get() != null) {
            throw new AssertionError(err.get());
        }
        return out.get();
    }

    /** Polls {@code condition} on the main thread until it holds, or fails the test. */
    static void waitUntil(String what, long timeoutMs, Callable<Boolean> condition) {
        long end = SystemClock.elapsedRealtime() + timeoutMs;
        while (SystemClock.elapsedRealtime() < end) {
            if (Boolean.TRUE.equals(onMain(condition))) {
                return;
            }
            SystemClock.sleep(50);
        }
        String url = null;
        try {
            url = String.valueOf(onMain(() -> lastView == null || lastView.webView() == null
                    ? null : lastView.webView().getUrl() + " title=" + lastView.webView().getTitle()));
        } catch (AssertionError ignored) {
            // best effort
        }
        fail("timed out waiting for: " + what + " (url " + url + ")");
    }

    /**
     * Destroys the views on the main thread, so none outlives its test: a view not destroyed stays
     * registered for sign-out until it is garbage collected. Null and destroyed views are fine.
     */
    static void destroy(AolaChatView... views) {
        onMain(() -> {
            for (AolaChatView v : views) {
                if (v != null) {
                    v.destroy();
                }
            }
        });
    }

    static void sleep(long ms) {
        SystemClock.sleep(ms);
    }

    /** Longer than the action gate's one-second window. */
    static void sleepPastThrottle() {
        SystemClock.sleep(ActionGate.MIN_INTERVAL_MS + 150);
    }

    /**
     * Puts {@code body} in the WebView as if it were the chat page, without any network. The
     * history address is the chat page too, so {@code getUrl()} reports it.
     */
    static void showAsChatPage(WebView w, String body) {
        String html = "<!doctype html><html><head><meta name='viewport' content='width=device-width'>"
                + "</head><body>" + body + "</body></html>";
        w.loadDataWithBaseURL(CHAT, html, "text/html", "utf-8", CHAT);
    }

    /** Shows {@code body} as the chat page and waits until it has finished loading. */
    static void showAsChatPageAndWait(final AolaChatView view, final String body) {
        onMain(() -> showAsChatPage(view.webView(), body));
        waitUntil("chat page loaded", 10_000, () ->
                CHAT.equals(view.webView().getUrl()) && view.webView().getProgress() == 100);
    }
}
