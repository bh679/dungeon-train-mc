package games.brennan.dungeontrain.train;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static games.brennan.dungeontrain.train.AfkRewind.MAX_REWIND_TICKS;
import static games.brennan.dungeontrain.train.AfkRewind.eligible;
import static games.brennan.dungeontrain.train.AfkRewind.rewindTicks;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An AFK pause rolls the train back by the ground it covered while the player was idle.
 *
 * <p>Two things have to hold: the amount (moving ticks in the window, never more than the client's
 * own idle time, never negative or huge), and that the roll-back moves every carriage of a train by
 * the same distance whether it was appended long ago, just now, or re-anchored in between.</p>
 */
class AfkRewindTest {

    private static final UUID TRAIN = UUID.nameUUIDFromBytes("rewind-train".getBytes());

    @BeforeEach
    @AfterEach
    void reset() {
        TrainMotionFreeze.clear();
    }

    @Test
    @DisplayName("the rewind is the idle window: 2 minutes idle rolls back 2400 ticks")
    void idleWindow() {
        assertEquals(2400L, rewindTicks(10_000L, 7_600L, 120_000L / 50L, 0L));
    }

    @Test
    @DisplayName("the client's idle time caps the window: a forged or late request only asks for less")
    void clientCaps() {
        assertEquals(600L, rewindTicks(10_000L, 0L, 600L, 0L));
    }

    @Test
    @DisplayName("ticks the train stood frozen in the window are not rolled back")
    void frozenExcluded() {
        assertEquals(1400L, rewindTicks(10_000L, 7_600L, 2400L, 1000L));
        assertEquals(0L, rewindTicks(10_000L, 7_600L, 2400L, 5000L));
    }

    @Test
    @DisplayName("never negative, never past the 5-minute cap, nothing for an unknown window")
    void bounds() {
        assertEquals(0L, rewindTicks(10_000L, 10_000L, 2400L, 0L));
        assertEquals(0L, rewindTicks(10_000L, -1L, 2400L, 0L));
        assertEquals(MAX_REWIND_TICKS, rewindTicks(1_000_000L, 0L, Long.MAX_VALUE, 0L));
    }

    @Test
    @DisplayName("under 10 seconds of moving idle rolls nothing back (a window losing focus mid-play)")
    void minimum() {
        assertEquals(0L, rewindTicks(10_000L, 10_000L - 199L, 199L, 0L));
        assertEquals(200L, rewindTicks(10_000L, 10_000L - 200L, 200L, 0L));
    }

    @Test
    @DisplayName("only a lone, living, ranked player on an integrated server")
    void eligibility() {
        assertTrue(eligible(false, false, 1, true, false, false));
        assertFalse(eligible(true, false, 1, true, false, false), "dedicated server");
        assertFalse(eligible(false, true, 2, true, false, false), "LAN with a friend");
        assertFalse(eligible(false, true, 1, true, false, false), "open to LAN, nobody joined: it never pauses");
        assertFalse(eligible(false, false, 1, false, false, false), "dead");
        assertFalse(eligible(false, false, 1, true, true, false), "spectator");
        assertFalse(eligible(false, false, 1, true, false, true), "Free Play");
    }

    @Test
    @DisplayName("old, young and re-anchored carriages all move back by exactly the rewind")
    void everyCarriageMovesTheSame() {
        long now = 10_000L;
        long rewind = 2400L;
        // spawned long ago, spawned 100 ticks ago (fewer elapsed ticks than the rewind), and re-anchored just now
        long[] spawns = {1_000L, now - 100L, now};
        for (long spawn : spawns) {
            long before = TrainTransformProvider.rewoundElapsedTicks(now, spawn, Long.MIN_VALUE, 0L, 0L);
            long after = TrainTransformProvider.rewoundElapsedTicks(now, spawn, Long.MIN_VALUE, 0L, rewind);
            assertEquals(rewind, before - after, "spawn " + spawn);
        }
    }

    @Test
    @DisplayName("a carriage that spawns after the rewind baselines past it and is not moved")
    void laterCarriageUnmoved() {
        TrainMotionFreeze.rewind(TRAIN, 2400L);
        long baseline = TrainMotionFreeze.rewoundTicks(TRAIN);
        long since = TrainMotionFreeze.rewoundTicks(TRAIN) - baseline;
        assertEquals(500L, TrainTransformProvider.rewoundElapsedTicks(10_500L, 10_000L, Long.MIN_VALUE, 0L, since));
    }

    @Test
    @DisplayName("rewinds add up per train; nonsense amounts are ignored; a server stop forgets them")
    void counter() {
        TrainMotionFreeze.rewind(TRAIN, 100L);
        TrainMotionFreeze.rewind(TRAIN, 50L);
        TrainMotionFreeze.rewind(TRAIN, 0L);
        TrainMotionFreeze.rewind(TRAIN, -10L);
        TrainMotionFreeze.rewind(null, 10L);
        assertEquals(150L, TrainMotionFreeze.rewoundTicks(TRAIN));
        assertEquals(0L, TrainMotionFreeze.frozenTicks(TRAIN), "a rewind is not frozen time");
        TrainMotionFreeze.clear();
        assertEquals(0L, TrainMotionFreeze.rewoundTicks(TRAIN));
    }
}
