package ai.aola.chat;

import android.content.Context;

/**
 * Lets your app handle a tap on a card in the chat, for example by opening its own screen for the
 * item.
 */
public interface AolaCardTapListener {
    /**
     * Called on the main thread when the visitor taps a card.
     *
     * @param context the context of the chat screen
     * @param card the card that was tapped
     * @return {@code true} if your app handled the tap; {@code false} to let the library open the
     *     card's web address in the browser
     */
    boolean onCardTap(Context context, AolaCard card);
}
