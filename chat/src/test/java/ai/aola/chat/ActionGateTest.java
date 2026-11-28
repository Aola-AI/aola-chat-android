package ai.aola.chat;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ActionGateTest {
    private long now = 50_000L;
    private final ActionGate gate = new ActionGate(() -> now);

    @Test
    public void firstReadyActionPasses() {
        assertTrue(gate.tryAcquire(true));
    }

    @Test
    public void notReadyNeverPasses() {
        assertFalse(gate.tryAcquire(false));
        now += 5_000;
        assertFalse(gate.tryAcquire(false));
    }

    @Test
    public void atMostOneActionPerSecond() {
        assertTrue(gate.tryAcquire(true));
        now += 100;
        assertFalse(gate.tryAcquire(true));
        now += 899; // 999 ms after the first
        assertFalse(gate.tryAcquire(true));
        now += 1; // exactly 1000 ms
        assertTrue(gate.tryAcquire(true));
        now += 500;
        assertFalse(gate.tryAcquire(true));
    }

    @Test
    public void hostileBurstEvery100msGivesOnePerSecond() {
        int passed = 0;
        for (int i = 0; i < 100; i++) { // 10 seconds of attempts every 100 ms
            if (gate.tryAcquire(true)) {
                passed++;
            }
            now += 100;
        }
        assertTrue("passed " + passed, passed == 10);
    }

    @Test
    public void droppedActionsDoNotConsumeTheThrottle() {
        // Not-ready attempts (hidden, covered, detached) must not start the one-second window.
        assertFalse(gate.tryAcquire(false));
        now += 10;
        assertTrue(gate.tryAcquire(true));
        now += 1_000;
        assertFalse(gate.tryAcquire(false));
        now += 1;
        assertTrue(gate.tryAcquire(true));
    }

    @Test
    public void clockAtZeroOrNegativeStillWorks() {
        // elapsedRealtime starts near zero after boot; the first action must still pass.
        now = 0;
        assertTrue(gate.tryAcquire(true));
        now = 999;
        assertFalse(gate.tryAcquire(true));
    }

    @Test
    public void throttledTellsWhetherTheWindowIsOpenWithoutUsingIt() {
        // The chat view asks this first, so its visibility checks run at most once a second
        // however fast the page sends.
        assertFalse(gate.throttled());
        assertFalse(gate.throttled()); // asking never starts a window
        assertTrue(gate.tryAcquire(true));
        assertTrue(gate.throttled());
        now += 999;
        assertTrue(gate.throttled());
        now += 1;
        assertFalse(gate.throttled());
        assertTrue(gate.tryAcquire(true));
        // A refused action does not open a window either.
        now += 5_000;
        assertFalse(gate.tryAcquire(false));
        assertFalse(gate.throttled());
    }

    @Test
    public void clockGoingBackwardsDoesNotUnlock() {
        assertTrue(gate.tryAcquire(true));
        now -= 10_000; // a broken clock must not let actions through early
        assertTrue(gate.throttled());
        assertFalse(gate.tryAcquire(true));
    }
}
