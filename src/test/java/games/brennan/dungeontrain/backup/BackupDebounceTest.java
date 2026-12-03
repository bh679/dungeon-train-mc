package games.brennan.dungeontrain.backup;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BackupDebounceTest {

    private static final UUID P = UUID.randomUUID();

    @Test
    @DisplayName("due 30 s after the last change; each change restarts the countdown")
    void quietPeriodRestarts() {
        BackupDebounce d = new BackupDebounce();
        d.changed(P, 0);
        d.changed(P, 20_000);
        assertTrue(d.due(49_999).isEmpty());
        assertEquals(List.of(P), d.due(50_000));
    }

    @Test
    @DisplayName("within 2 min of a backup, changes wait for the cooldown, then run once")
    void cooldownHoldsButKeepsChange() {
        BackupDebounce d = new BackupDebounce();
        d.changed(P, 0);
        d.ran(P, 30_000);
        assertFalse(d.pending(P));
        d.changed(P, 40_000);              // quiet over at 70 s, cooldown until 150 s
        assertTrue(d.due(149_999).isEmpty());
        assertEquals(List.of(P), d.due(150_000));
        d.changed(P, 140_000);             // a change late in the cooldown still restarts the countdown
        assertEquals(170_000, d.dueAt(P));
    }

    @Test
    @DisplayName("after the cooldown, only the 30 s countdown applies")
    void cooldownOver() {
        BackupDebounce d = new BackupDebounce();
        d.ran(P, 0);
        d.changed(P, 500_000);
        assertEquals(530_000, d.dueAt(P));
    }

    @Test
    @DisplayName("forget drops a pending change; nothing pending is never due")
    void forget() {
        BackupDebounce d = new BackupDebounce();
        assertEquals(-1, d.dueAt(P));
        d.changed(P, 0);
        d.forget(P);
        assertTrue(d.due(1_000_000).isEmpty());
    }
}
