package ai.aola.chat;

import android.app.Activity;
import android.os.Bundle;

/**
 * Test-only: a screen of the "host app" that opens its own web links (like a verified App Link
 * such as {@code https://own-app.example/transfer?to=...}). The chat must never start it.
 */
public class OwnLinkActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        finish();
    }
}
