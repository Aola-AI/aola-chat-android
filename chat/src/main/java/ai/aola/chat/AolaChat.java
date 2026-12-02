package ai.aola.chat;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;

/**
 * Opens a business's Aola chat in your app.
 *
 * <p>{@link #open(Context, String)} shows the chat full screen in {@link AolaChatActivity}. To put
 * the chat inside your own layout, use {@link AolaChatView} instead.
 */
public final class AolaChat {
    static final String EXTRA_SLUG = "ai.aola.chat.SLUG";
    static final String EXTRA_REF = "ai.aola.chat.REF";
    static final String EXTRA_USER_TOKEN = "ai.aola.chat.USER_TOKEN";

    private static volatile AolaCardTapListener cardTapListener;

    private AolaChat() {}

    /**
     * Opens the chat full screen.
     *
     * @param context any context; from a non-activity context (for example the {@code
     *     Application}) the chat opens in a new task
     * @param slug the chat's address name, as in {@code https://chat.aola.ai/c/<slug>}. An
     *     invalid slug opens an empty screen.
     */
    public static void open(Context context, String slug) {
        open(context, slug, (String) null);
    }

    /**
     * Opens the chat full screen and tells the business where the visitor came from.
     *
     * @param context any context; from a non-activity context the chat opens in a new task
     * @param slug the chat's address name, as in {@code https://chat.aola.ai/c/<slug>}
     * @param ref a short label for where the chat was opened, 1 to 40 characters from {@code
     *     a-z}, {@code 0-9}, {@code _} and {@code -}; null or invalid means {@code "android"}
     */
    public static void open(Context context, String slug, String ref) {
        open(context, slug, new Options().ref(ref));
    }

    /**
     * Opens the chat full screen with {@link Options}, for example for a signed-in customer.
     *
     * <p>The full-screen chat uses the {@link Options#userToken(String) token} when it is first
     * created. After a rotation, process death or a relaunch from the recent apps list it shows the
     * chat stored on the device, and the token is not used again.
     *
     * @param context any context; from a non-activity context the chat opens in a new task
     * @param slug the chat's address name, as in {@code https://chat.aola.ai/c/<slug>}
     * @param options the options; read once, during this call. Null opens a guest chat, as {@link
     *     #open(Context, String)} does.
     */
    public static void open(Context context, String slug, Options options) {
        Activity activity = activityOf(context);
        Context starter = activity != null ? activity : context;
        Intent intent = new Intent(starter, AolaChatActivity.class)
                .putExtra(EXTRA_SLUG, slug)
                .putExtra(EXTRA_REF, options != null ? options.ref : null);
        if (options != null && options.userToken != null) {
            intent.putExtra(EXTRA_USER_TOKEN, options.userToken);
        }
        if (activity == null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        starter.startActivity(intent);
    }

    /**
     * Sets who handles a tap on a card in the chat, for both {@link AolaChatActivity} and every
     * {@link AolaChatView}. Without a listener, or when it returns {@code false} or throws, the
     * card's web address opens in the browser.
     *
     * <p>The library keeps this listener until you replace it, so it should not hold on to an
     * activity; use the context it is given instead. The card's address comes from a web page:
     * check its host before you open a screen of your own for it.
     *
     * @param listener the listener, or null to always open cards in the browser
     */
    public static void setOnCardTapListener(AolaCardTapListener listener) {
        cardTapListener = listener;
    }

    static AolaCardTapListener cardTapListener() {
        return cardTapListener;
    }

    /** The activity behind {@code context}, or null when there is none. */
    static Activity activityOf(Context context) {
        Context c = context;
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) {
                return (Activity) c;
            }
            Context base = ((ContextWrapper) c).getBaseContext();
            if (base == c) {
                break;
            }
            c = base;
        }
        return null;
    }

    /** Options for opening a chat. Create one, set what you need, and pass it on. */
    public static final class Options {
        String ref;
        String userToken;

        /** Creates empty options: the default ref and no signed-in customer. */
        public Options() {}

        /**
         * Tells the business where the visitor came from.
         *
         * @param ref a short label, 1 to 40 characters from {@code a-z}, {@code 0-9}, {@code _}
         *     and {@code -}; null or invalid means {@code "android"}
         * @return these options
         */
        public Options ref(String ref) {
            this.ref = ref;
            return this;
        }

        /**
         * Opens the chat for a signed-in customer. Pass the JWT your server signed for this
         * customer, fresh for each open. The library never logs it. A value that is not
         * JWT-shaped, or is longer than 4096 characters, is ignored and the chat opens as a guest.
         *
         * @param userToken the customer's JWT, or null for a guest
         * @return these options
         */
        public Options userToken(String userToken) {
            this.userToken = userToken;
            return this;
        }
    }
}
