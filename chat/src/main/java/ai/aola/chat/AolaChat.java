package ai.aola.chat;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Opens a business's Aola chat in your app.
 *
 * <p>{@link #open(Context, String)} shows the chat full screen in {@link AolaChatActivity}. To put
 * the chat inside your own layout, use {@link AolaChatView} instead. For a signed-in customer, pass
 * their token in {@link Options}; when they sign out of your app, call {@link #signOut(Context)}.
 */
public final class AolaChat {
    static final String EXTRA_SLUG = "ai.aola.chat.SLUG";
    static final String EXTRA_REF = "ai.aola.chat.REF";
    static final String EXTRA_USER_TOKEN = "ai.aola.chat.USER_TOKEN";
    /** The origin whose stored data {@link #signOut} removes. */
    static final String CHAT_ORIGIN = "https://chat.aola.ai";
    /** How often a sign-out checks whether every chat page is gone, before it clears storage. */
    private static final long PAGES_GONE_CHECK_MS = 50;
    /** A sign-out clears storage after this long even if a chat page is not gone yet. */
    private static final long PAGES_GONE_MAX_MS = 2000;

    private static volatile AolaCardTapListener cardTapListener;
    /** Removes the chat's stored data. Tests replace it. */
    static volatile ChatStorage.Wiper wiper = ChatStorage.SYSTEM;
    /**
     * Every chat view not yet destroyed, held weakly so a view the app dropped without {@link
     * AolaChatView#destroy()} can still be collected. Guarded by itself.
     */
    private static final Map<AolaChatView, Boolean> views = new WeakHashMap<>();
    /** Sign-outs started and not yet done. Changed on the main thread only; volatile for tests. */
    private static volatile int signOutsRunning;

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
     * @param options the options; read once, during this call. Null is the same as {@link
     *     #open(Context, String)}.
     */
    public static void open(Context context, String slug, Options options) {
        Activity activity = activityOf(context);
        Context starter = activity != null ? activity : context;
        Intent intent = new Intent(starter, AolaChatActivity.class)
                .putExtra(EXTRA_SLUG, slug)
                .putExtra(EXTRA_REF, options != null ? options.ref : null);
        if (options != null && ChatAddress.isUserToken(options.userToken)) {
            // Only a token the chat would use: an oversized one could make startActivity fail.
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

    /**
     * Signs the customer out of the chat on this device. Call it when the customer signs out of
     * your app, after you stop passing their token to {@link Options#userToken(String)}.
     *
     * <p>It returns at once, and may be called from any thread. It removes what {@code
     * chat.aola.ai} stored in your app's WebView, so the next person who uses the device does not
     * see the customer's chat; what other sites stored stays. The pages of chats on screen ({@link
     * AolaChatView}, {@link AolaChatActivity}) are dropped first: it waits up to 2 seconds for them
     * to be gone before it clears, and then those chats load again as guests. A chat asked for
     * meanwhile waits until the clearing is over.
     *
     * <p>Call it in the app process that shows the chat. If the system WebView cannot run (for
     * example while it is being updated), the stored chat may not be cleared.
     *
     * @param context any context; only its application context is kept
     */
    public static void signOut(Context context) {
        Context app = context.getApplicationContext();
        final Context appContext = app != null ? app : context;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    signOut(appContext);
                }
            });
            return;
        }
        startSignOut(appContext);
    }

    /**
     * On the main thread: drops every chat page, clears storage once they are gone (or after
     * {@link #PAGES_GONE_MAX_MS}), and when the last running sign-out is done, the chats load again.
     */
    private static void startSignOut(final Context app) {
        signOutsRunning++;
        final long started = SystemClock.uptimeMillis();
        final Handler main = new Handler(Looper.getMainLooper());
        final Runnable done = new Runnable() {
            private boolean ran;

            @Override
            public void run() {
                if (Looper.myLooper() != Looper.getMainLooper()) {
                    main.post(this);
                    return;
                }
                if (ran) {
                    return; // only once per sign-out
                }
                ran = true;
                signOutsRunning--;
                if (signOutsRunning == 0) {
                    for (AolaChatView view : registeredViews()) {
                        view.endSignOut();
                    }
                }
            }
        };
        Runnable wipeOncePagesGone = new Runnable() {
            @Override
            public void run() {
                if (!allPagesGone() && SystemClock.uptimeMillis() - started < PAGES_GONE_MAX_MS) {
                    main.postDelayed(this, PAGES_GONE_CHECK_MS);
                    return;
                }
                try {
                    wiper.wipe(app, done);
                } catch (RuntimeException e) {
                    done.run(); // the sign-out must end, or no chat would ever load again
                }
            }
        };
        try {
            for (AolaChatView view : registeredViews()) {
                view.beginSignOut();
            }
        } finally {
            wipeOncePagesGone.run();
        }
    }

    private static boolean allPagesGone() {
        for (AolaChatView view : registeredViews()) {
            if (!view.holdsNoPage()) {
                return false;
            }
        }
        return true;
    }

    /** True while a sign-out runs: no chat may be asked for. */
    static boolean isSigningOut() {
        return signOutsRunning > 0;
    }

    /** A new chat view; {@link #signOut} reaches it until it is destroyed. */
    static void register(AolaChatView view) {
        synchronized (views) {
            views.put(view, Boolean.TRUE);
        }
    }

    static void unregister(AolaChatView view) {
        synchronized (views) {
            views.remove(view);
        }
    }

    /** A copy, so a view may register or unregister while the caller goes through it. */
    private static List<AolaChatView> registeredViews() {
        synchronized (views) {
            return new ArrayList<>(views.keySet());
        }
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
         * customer, fresh for each open. The library never logs it.
         *
         * <p>Null, or a value that is not JWT-shaped or is longer than 4096 characters, signs no
         * one in: the chat stored on the device shows (a guest chat if none is stored). To sign a
         * customer out, call {@link AolaChat#signOut(Context)}.
         *
         * @param userToken the customer's JWT, or null for no sign-in
         * @return these options
         */
        public Options userToken(String userToken) {
            this.userToken = userToken;
            return this;
        }
    }
}
