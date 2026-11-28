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
        // The address travels in the intent, so a recreated activity (rotation, process death)
        // shows the same chat.
        Intent intent = getIntent();
        chatView.load(intent.getStringExtra(AolaChat.EXTRA_SLUG), intent.getStringExtra(AolaChat.EXTRA_REF));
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
     * Older versions resize the window for the keyboard themselves ({@code adjustResize}).
     */
    private static void drawEdgeToEdge(Window window, View content) {
        if (Build.VERSION.SDK_INT < 30) {
            return;
        }
        window.setDecorFitsSystemWindows(false);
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
