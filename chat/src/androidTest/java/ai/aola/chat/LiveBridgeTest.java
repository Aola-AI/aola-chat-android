package ai.aola.chat;

import static ai.aola.chat.TestSupport.VALID_CARD_JS;
import static ai.aola.chat.TestSupport.onMain;
import static ai.aola.chat.TestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeTrue;

import android.os.Bundle;
import android.view.ViewGroup;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Loads the real chat page of a test chat and checks that a card message from it reaches the app.
 * Runs only when the instrumentation argument {@code aolaTestSlug} names that chat; nothing is
 * typed into the chat.
 */
@RunWith(AndroidJUnit4.class)
public class LiveBridgeTest {
    @Test
    public void bridgeDeliversCardFromRealPage() {
        Bundle args = InstrumentationRegistry.getArguments();
        final String slug = args.getString("aolaTestSlug");
        assumeTrue("aolaTestSlug not set; live test skipped", slug != null && !slug.isEmpty());

        RecordingListener listener = new RecordingListener();
        AolaChat.setOnCardTapListener(listener);
        try (ActivityScenario<TestHostActivity> scenario = ActivityScenario.launch(TestHostActivity.class)) {
            final AtomicReference<AolaChatView> ref = new AtomicReference<>();
            scenario.onActivity(a -> {
                AolaChatView v = new AolaChatView(a);
                a.root.addView(v, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                v.load(slug);
                ref.set(v);
            });
            final AolaChatView view = ref.get();
            waitUntil("page finished", 30_000, () -> view.webView().getProgress() == 100
                    && LinkPolicy.isChatPage(view.webView().getUrl()));
            waitUntil("window focus", 10_000, () -> view.hasWindowFocus());
            // Test-only: the library itself never runs JavaScript in the page.
            onMain(() -> view.webView().evaluateJavascript(
                    "window.AolaAndroid.postMessage(" + VALID_CARD_JS + ")", null));
            waitUntil("card delivered", 5_000, () -> listener.count() == 1);
            assertEquals("a1b2c3d4", listener.cards().get(0).getItemId());
        } finally {
            AolaChat.setOnCardTapListener(null);
        }
    }
}
