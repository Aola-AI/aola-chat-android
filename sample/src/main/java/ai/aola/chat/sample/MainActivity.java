package ai.aola.chat.sample;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.Toast;
import ai.aola.chat.AolaChat;

/** One button that opens the chat. Replace "my-shop" with your chat's slug. */
public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Set the card listener once. Here it only shows the card's link and returns false, so the
        // link opens in the browser. In your app, open your own screen and return true.
        AolaChat.setOnCardTapListener((context, card) -> {
            Toast.makeText(context, card.getUrl().toString(), Toast.LENGTH_LONG).show();
            return false;
        });

        Button open = new Button(this);
        open.setText("Chat with us");
        open.setOnClickListener(v -> AolaChat.open(this, "my-shop"));

        FrameLayout root = new FrameLayout(this);
        root.addView(open, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        setContentView(root);
    }
}
