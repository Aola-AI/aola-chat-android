package ai.aola.chat;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Insets;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

/**
 * The full-screen chat opened by {@link AolaChat#open}. It is declared by the library and is not
 * exported; start it through {@link AolaChat#open} rather than directly.
 */
public final class AolaChatActivity extends Activity {
    private AolaChatView chatView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        chatView = new AolaChatView(this);
        chatView.setBackgroundColor(Color.WHITE);
        drawEdgeToEdge(getWindow(), chatView);
        setContentView(chatView);
        // Slug and ref come from the intent every time. The token is used only when the activity
        // is first created, never when it is recreated (rotation, process death) or relaunched
        // from Recents with the old intent, so the page shows the chat it stored on the device.
        // It is read once and removed from this intent at once, used or not, so the activity
        // does not keep it (a recreation in this process gets the same intent object). Android
        // keeps its own copy of the intent for process death and Recents: hence the two checks.
        Intent intent = getIntent();
        boolean first = savedInstanceState == null
                && (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0;
        String token = first ? intent.getStringExtra(AolaChat.EXTRA_USER_TOKEN) : null;
        intent.removeExtra(AolaChat.EXTRA_USER_TOKEN);
        chatView.load(intent.getStringExtra(AolaChat.EXTRA_SLUG),
                new AolaChat.Options().ref(intent.getStringExtra(AolaChat.EXTRA_REF)).userToken(token));
    }

    @Override
    protected void onDestroy() {
        chatView.destroy();
        super.onDestroy();
    }

    // Package-private, for tests.
    AolaChatView chatView() {
        return chatView;
    }

    /**
     * From API 30 the chat draws behind the system bars and keeps its content clear of them and of
     * the keyboard with padding, the same way on every version (API 35 always draws edge to edge).
     * The bars are see-through, so the chat's white page shows under their dark icons; the theme's
     * own bars are opaque (grey, and black for the navigation bar on Android 11 to 13), and dark
     * icons barely show on them. With 3-button navigation Android still draws a scrim behind the
     * buttons, since navigation bar contrast stays enforced. API 35 makes the bars see-through by
     * itself for apps that target it, and ignores the colours set here.
     *
     * <p>Older versions keep the theme's bars, with light icons, and resize the window for the
     * keyboard themselves ({@code adjustResize}).
     */
    @SuppressWarnings("deprecation") // the bar colours are deprecated from API 35, where bars are see-through
    private static void drawEdgeToEdge(Window window, View content) {
        if (Build.VERSION.SDK_INT < 30) {
            return;
        }
        window.setDecorFitsSystemWindows(false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                if (Build.VERSION.SDK_INT < 30) {
                    return insets;
                }
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout()
                        | WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return WindowInsets.CONSUMED;
            }
        });
        WindowInsetsController controller = window.getInsetsController();
        if (controller != null) {
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            controller.setSystemBarsAppearance(light, light);
        }
    }
}
