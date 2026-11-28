package ai.aola.chat.sample;

import android.app.Application;
import android.widget.Toast;
import ai.aola.chat.AolaChat;

/** Sets the card listener once, when the app starts. */
public class SampleApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        // Here the listener only shows the card's link and returns false, so the link opens in the
        // browser. In your app, check the link's host, open your own screen and return true.
        AolaChat.setOnCardTapListener((context, card) -> {
            Toast.makeText(context, card.getUrl().toString(), Toast.LENGTH_LONG).show();
            return false;
        });
    }
}
