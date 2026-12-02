package ai.aola.chat.sample;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import ai.aola.chat.AolaChat;

/**
 * One button that opens the chat. Replace "my-shop" with your chat's slug. The card listener is
 * set in {@link SampleApp}.
 */
public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Button open = new Button(this);
        open.setText(R.string.open_chat);
        open.setOnClickListener(v -> AolaChat.open(this, "my-shop",
                new AolaChat.Options().userToken(signedInToken())));

        FrameLayout root = new FrameLayout(this);
        root.addView(open, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        setContentView(root);
    }

    /**
     * Your server's token for the signed-in customer, fetched fresh each time. Null signs no one
     * in: the chat stored on the device shows (a guest chat if none is stored). To sign a customer
     * out, call AolaChat.signOut.
     */
    private String signedInToken() {
        return null;
    }
}
