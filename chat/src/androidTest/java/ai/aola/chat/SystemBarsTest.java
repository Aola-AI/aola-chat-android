package ai.aola.chat;

import static ai.aola.chat.TestSupport.waitUntil;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Insets;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * The full-screen chat draws behind the system bars from Android 11 on and asks for dark bar
 * icons, so the bars themselves must be see-through: the theme's own bars are opaque (grey, and a
 * black navigation bar on Android 11 to 13), and dark icons would barely show on them. Nothing
 * loads: the activity gets no slug.
 */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 30)
public class SystemBarsTest {
    @Test
    @SuppressWarnings("deprecation") // the bar colours are deprecated on Android 15, still readable
    public void barsAreSeeThroughWithDarkIconsAndTheChatKeepsClearOfThem() {
        Context app = ApplicationProvider.getApplicationContext();
        Intent intent = new Intent(app, AolaChatActivity.class);
        try (ActivityScenario<AolaChatActivity> s = ActivityScenario.launch(intent)) {
            final AtomicReference<AolaChatActivity> activity = new AtomicReference<>();
            s.onActivity(activity::set);
            final AolaChatView chat = activity.get().chatView();
            TestSupport.lastView = chat;
            waitUntil("insets applied", 10_000, () -> chat.getRootWindowInsets() != null
                    && chat.getPaddingTop() > 0);
            s.onActivity(a -> {
                Window w = a.getWindow();
                assertEquals("status bar colour", Color.TRANSPARENT, w.getStatusBarColor());
                assertEquals("navigation bar colour", Color.TRANSPARENT, w.getNavigationBarColor());
                // With 3-button navigation Android keeps a scrim behind the buttons.
                assertTrue(w.isNavigationBarContrastEnforced());
                int dark = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                assertEquals("dark bar icons", dark, w.getInsetsController().getSystemBarsAppearance() & dark);

                Insets bars = chat.getRootWindowInsets().getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                assertEquals("clear of the status bar", bars.top, chat.getPaddingTop());
                assertEquals("clear of the navigation bar", bars.bottom, chat.getPaddingBottom());
                assertEquals(bars.left, chat.getPaddingLeft());
                assertEquals(bars.right, chat.getPaddingRight());
            });
        }
    }
}
