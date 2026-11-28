package ai.aola.chat;

import android.net.Uri;

/**
 * A card the visitor tapped in the chat: an event or a product shown by the assistant.
 *
 * <p>Instances are created by the library and handed to {@link AolaCardTapListener}.
 */
public final class AolaCard {
    private final Uri url;
    private final String itemId;
    private final String kind;

    AolaCard(CardMessage message) {
        this.url = Uri.parse(message.url);
        this.itemId = message.itemId;
        this.kind = message.kind;
    }

    /** The web address of the item. Always an absolute {@code https} address with a host. */
    public Uri getUrl() {
        return url;
    }

    /** The item's identifier: 1 to 64 characters from {@code a-z}, {@code 0-9}, {@code _} and {@code -}. */
    public String getItemId() {
        return itemId;
    }

    /** What the card shows: {@code "event"} or {@code "product"}. */
    public String getKind() {
        return kind;
    }
}
