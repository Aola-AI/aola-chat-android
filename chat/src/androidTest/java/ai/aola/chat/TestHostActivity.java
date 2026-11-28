package ai.aola.chat;

import android.app.Activity;
import android.os.Bundle;
import android.widget.FrameLayout;

/** Test-only screen: an empty frame the tests put views into. */
public class TestHostActivity extends Activity {
    FrameLayout root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        root = new FrameLayout(this);
        setContentView(root);
    }
}
