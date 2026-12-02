package ai.aola.chat;

import static ai.aola.chat.TestSupport.VALID_CARD_JS;
import static ai.aola.chat.TestSupport.onMain;
import static ai.aola.chat.TestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.ViewGroup;
import android.webkit.WebView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.webkit.WebViewCompat;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Loads the real chat page of a test chat and checks that the page really works inside the
 * library: its UI renders, the library refused none of its requests, and a card message from it
 * reaches the app. Runs only when the instrumentation argument {@code aolaTestSlug} names that
 * chat; nothing is typed into the chat and nothing is sent.
 */
@RunWith(AndroidJUnit4.class)
public class LiveBridgeTest {
    /** The chat page needs a modern WebView (its script targets ES2019). */
    private static final int MIN_WEBVIEW_MAJOR = 80;

    /** "ui" once the page's app root has rendered a form, a text box or an input. */
    private static final String RENDERED_PROBE = "(function(){var a=document.getElementById('aola-app');"
            + "if(!a){return 'no #aola-app';}if(!a.firstElementChild){return '#aola-app is empty';}"
            + "return a.querySelectorAll('form,textarea,input').length>0?'ui':'#aola-app has no form or composer';})()";

    @Test
    public void bridgeDeliversCardFromRealPage() {
        Bundle args = InstrumentationRegistry.getArguments();
        final String slug = args.getString("aolaTestSlug");
        assumeTrue("aolaTestSlug not set; live test skipped", slug != null && !slug.isEmpty());

        String webViewVersion = webViewVersion();
        assertTrue("The chat page needs Android System WebView " + MIN_WEBVIEW_MAJOR + " or newer, but this device"
                + " has " + webViewVersion + ". Update the WebView (or use a newer system image) to run the live test.",
                majorOf(webViewVersion) >= MIN_WEBVIEW_MAJOR);

        RecordingListener listener = new RecordingListener();
        AolaChat.setOnCardTapListener(listener);
        final AtomicReference<AolaChatView> ref = new AtomicReference<>();
        try (ActivityScenario<TestHostActivity> scenario = ActivityScenario.launch(TestHostActivity.class)) {
            final AtomicReference<GuardRecorder> guard = new AtomicReference<>();
            scenario.onActivity(a -> {
                AolaChatView v = new AolaChatView(a);
                a.root.addView(v, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                guard.set(GuardRecorder.install(v));
                v.load(slug);
                ref.set(v);
            });
            final AolaChatView view = ref.get();
            TestSupport.lastView = view;
            waitUntil("page finished", 30_000, () -> view.webView().getProgress() == 100
                    && LinkPolicy.isChatPage(view.webView().getUrl()));
            waitUntil("window focus", 10_000, () -> view.hasWindowFocus());

            // The page's own UI must be there, not just the bridge object (which exists even on a
            // blank page).
            String rendered = awaitProbe(view, RENDERED_PROBE, "\"ui\"", 20_000);
            if (!"\"ui\"".equals(rendered)) {
                fail("The chat page did not render its UI on WebView " + webViewVersion + ": " + rendered
                        + "; requests the library refused: " + guard.get().refused());
            }

            // Test-only: the library itself never runs JavaScript in the page.
            onMain(() -> view.webView().evaluateJavascript(
                    "window.AolaAndroid.postMessage(" + VALID_CARD_JS + ")", null));
            waitUntil("card delivered", 5_000, () -> listener.count() == 1);
            assertEquals("a1b2c3d4", listener.cards().get(0).getItemId());

            assertTrue("the library refused requests the real page made: " + guard.get().refused(),
                    guard.get().refused().isEmpty());
        } finally {
            AolaChat.setOnCardTapListener(null);
            TestSupport.destroy(ref.get()); // so no later sign-out reaches it
        }
    }

    private static String webViewVersion() {
        Context c = ApplicationProvider.getApplicationContext();
        PackageInfo p = WebViewCompat.getCurrentWebViewPackage(c);
        return p == null || p.versionName == null ? "unknown" : p.packageName + " " + p.versionName;
    }

    /** The major version in "package 124.0.6367.219", or -1. */
    static int majorOf(String version) {
        int space = version.lastIndexOf(' ');
        String v = space >= 0 ? version.substring(space + 1) : version;
        int dot = v.indexOf('.');
        try {
            return Integer.parseInt(dot >= 0 ? v.substring(0, dot) : v);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Runs {@code script} in the page until it returns {@code wanted}; returns the last result. */
    private static String awaitProbe(AolaChatView view, String script, String wanted, long timeoutMs) {
        long end = SystemClock.elapsedRealtime() + timeoutMs;
        String last = null;
        while (SystemClock.elapsedRealtime() < end) {
            last = evaluate(view.webView(), script);
            if (wanted.equals(last)) {
                return last;
            }
            SystemClock.sleep(250);
        }
        return last;
    }

    /** Test-only: evaluates JavaScript in the page and returns its JSON-encoded result. */
    private static String evaluate(final WebView w, final String script) {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<String> out = new AtomicReference<>();
        onMain(() -> w.evaluateJavascript(script, value -> {
            out.set(value);
            done.countDown();
        }));
        try {
            done.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return out.get();
    }
}
