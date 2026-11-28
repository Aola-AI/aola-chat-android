package ai.aola.chat;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import java.util.ArrayList;
import java.util.List;

/**
 * Records every activity start of the test process and blocks it, so no browser, mail or phone
 * app ever opens and no page outside the chat is loaded. Needs API 26 (catch-all monitor).
 */
final class StartedIntents implements AutoCloseable {
    private final List<Intent> intents = new ArrayList<>();
    private final Instrumentation.ActivityMonitor monitor;

    StartedIntents() {
        monitor = new Instrumentation.ActivityMonitor() {
            @Override
            public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                synchronized (intents) {
                    intents.add(new Intent(intent));
                }
                return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null);
            }
        };
        TestSupport.instrumentation().addMonitor(monitor);
    }

    List<Intent> all() {
        synchronized (intents) {
            return new ArrayList<>(intents);
        }
    }

    /** The data addresses of the ACTION_VIEW intents, in order. */
    List<String> views() {
        List<String> out = new ArrayList<>();
        for (Intent i : all()) {
            if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) {
                out.add(i.getData().toString());
            }
        }
        return out;
    }

    void clear() {
        synchronized (intents) {
            intents.clear();
        }
    }

    @Override
    public void close() {
        TestSupport.instrumentation().removeMonitor(monitor);
    }
}
