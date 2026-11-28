package ai.aola.chat;

import android.content.Context;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.List;

/** A card listener that records each call and answers as told. */
final class RecordingListener implements AolaCardTapListener {
    enum Answer { HANDLED, NOT_HANDLED, THROW }

    volatile Answer answer = Answer.HANDLED;
    private final List<AolaCard> cards = new ArrayList<>();
    private final List<Long> times = new ArrayList<>();
    private final List<Context> contexts = new ArrayList<>();

    @Override
    public synchronized boolean onCardTap(Context context, AolaCard card) {
        cards.add(card);
        times.add(SystemClock.elapsedRealtime());
        contexts.add(context);
        switch (answer) {
            case THROW:
                throw new IllegalStateException("listener bug");
            case NOT_HANDLED:
                return false;
            default:
                return true;
        }
    }

    synchronized int count() {
        return cards.size();
    }

    synchronized List<AolaCard> cards() {
        return new ArrayList<>(cards);
    }

    synchronized List<Long> times() {
        return new ArrayList<>(times);
    }

    synchronized List<Context> contexts() {
        return new ArrayList<>(contexts);
    }
}
