package ai.aola.chat;

/**
 * Decides whether the page may make the app do something visible right now: open a link outside
 * the app, or hand a card to the app's listener. Both paths share one gate, so a page cannot get
 * past the limit by mixing them.
 *
 * <p>An action passes only while the visitor can see the chat (the caller checks that and passes
 * {@code ready}), and at most once per second. An action that is refused does not start a new
 * one-second window. Pure Java so the JVM tests can drive it with a fake clock.
 */
final class ActionGate {
    /** Milliseconds since some fixed point that never goes backwards. */
    interface Clock {
        long now();
    }

    static final long MIN_INTERVAL_MS = 1000;

    private final Clock clock;
    private boolean used;
    private long last;

    ActionGate(Clock clock) {
        this.clock = clock;
    }

    /**
     * True while the one-second window of the last action is still open, so nothing may pass
     * yet. Asking changes nothing; callers ask first and skip their own checks while it is true.
     */
    boolean throttled() {
        return used && clock.now() - last < MIN_INTERVAL_MS;
    }

    /** True if an action may happen now; the action then counts against the limit. */
    boolean tryAcquire(boolean ready) {
        if (!ready) {
            return false;
        }
        long now = clock.now();
        if (used && now - last < MIN_INTERVAL_MS) {
            return false;
        }
        used = true;
        last = now;
        return true;
    }
}
