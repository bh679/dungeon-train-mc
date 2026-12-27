package games.brennan.dungeontrain.perf;

import games.brennan.dungeontrain.perf.TickPhaseClock.ChunkPart;
import games.brennan.dungeontrain.perf.TickPhaseClock.EntityGroup;
import games.brennan.dungeontrain.perf.TickPhaseClock.Phase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Drives {@link TickPhaseClock} with a hand-stepped clock: 1 ms per step. */
final class TickPhaseClockTest {

    private long now;
    private final TickPhaseClock clock = new TickPhaseClock(() -> now);
    private final Object level = new Object();

    private void ms(long n) {
        now += n * 1_000_000L;
    }

    /** One tick: 1 ms server pre, a level with 2 ms events, 3 ms world, 10 ms entities, 4 ms post, 5 ms connections. */
    private void tick() {
        clock.start();
        ms(1);
        clock.enter(level);
        ms(2);
        clock.switchTo(Phase.WORLD);
        ms(3);
        clock.switchTo(Phase.ENTITIES);
        ms(10);
        clock.switchTo(Phase.EV_POST);
        ms(4);
        clock.exit();
        clock.switchTo(Phase.CONN);
        ms(5);
        clock.end();
        ms(25); // between ticks: nobody's time
    }

    @Test
    @DisplayName("phases partition the tick: every millisecond lands in exactly one")
    void partition() {
        tick();
        tick();
        TickPhaseClock.Window w = clock.drainWindow(level);
        assertEquals(2, w.ticks());
        assertEquals(1.0, w.serverMs(Phase.SRV_PRE), 1e-9);
        assertEquals(2.0, w.levelMs(Phase.EV_PRE), 1e-9);
        assertEquals(3.0, w.levelMs(Phase.WORLD), 1e-9);
        assertEquals(10.0, w.levelMs(Phase.ENTITIES), 1e-9);
        assertEquals(4.0, w.levelMs(Phase.EV_POST), 1e-9);
        assertEquals(5.0, w.serverMs(Phase.CONN), 1e-9);
        assertEquals(25.0, w.totalMs(), 1e-9, "the 25 ms between ticks is not counted");
    }

    @Test
    @DisplayName("a drain mid-tick sees only completed ticks")
    void wholeTicksOnly() {
        tick();
        clock.start();
        ms(1);
        clock.enter(level);
        ms(7);
        TickPhaseClock.Window w = clock.drainWindow(level);
        assertEquals(1, w.ticks());
        assertEquals(2.0, w.levelMs(Phase.EV_PRE), 1e-9);
        clock.exit();
        clock.end();
        TickPhaseClock.Window next = clock.drainWindow(level);
        assertEquals(1, next.ticks());
        assertEquals(7.0, next.levelMs(Phase.EV_PRE), 1e-9);
    }

    @Test
    @DisplayName("nested work is taken out of its parent phase")
    void pushPop() {
        clock.start();
        clock.enter(level);
        clock.switchTo(Phase.ENTITIES);
        ms(4);
        Phase outer = clock.pushPhase(Phase.CHUNK_WAIT);
        ms(30);
        clock.popPhase(outer);
        ms(6);
        clock.exit();
        clock.end();
        TickPhaseClock.Window w = clock.drainWindow(level);
        assertEquals(10.0, w.levelMs(Phase.ENTITIES), 1e-9);
        assertEquals(30.0, w.levelMs(Phase.CHUNK_WAIT), 1e-9);
    }

    @Test
    @DisplayName("the entity phase reads live, without the nested time")
    void entityNanosNow() {
        clock.start();
        clock.enter(level);
        clock.switchTo(Phase.ENTITIES);
        ms(4);
        long before = clock.phaseNanosNow(Phase.ENTITIES);
        Phase outer = clock.pushPhase(Phase.PHYS);
        ms(50);
        clock.popPhase(outer);
        ms(3);
        assertEquals(3_000_000L, clock.phaseNanosNow(Phase.ENTITIES) - before);
        clock.addEntity(EntityGroup.CARRIAGE, 3_000_000L);
        clock.exit();
        clock.end();
        assertEquals(3.0, clock.drainWindow(level).entityMs(EntityGroup.CARRIAGE), 1e-9);
    }

    @Test
    @DisplayName("chunk markers outside the level's chunk phase are ignored")
    void chunkMarkersOnlyInChunkPhase() {
        clock.start();
        clock.switchTo(Phase.SAVE);
        ms(8);
        clock.switchChunk(Phase.CHUNK_UNLOAD); // ServerChunkCache.tick called from the save
        ms(2);
        clock.end();
        TickPhaseClock.Window w = clock.drainWindow(level);
        assertEquals(0, w.ticks(), "a level that never ticked has no window");
        assertEquals(10_000_000L, w.server()[Phase.SAVE.ordinal()]);
        assertEquals(0L, w.server()[Phase.CHUNK_UNLOAD.ordinal()]);
    }

    @Test
    @DisplayName("chunk parts add up to chunk ticking, without nested work")
    void chunkParts() {
        clock.start();
        clock.enter(level);
        clock.switchChunkPart(ChunkPart.SPAWN); // not chunk ticking yet: ignored
        ms(1);
        clock.switchTo(Phase.CHUNK_TICKETS);
        ms(2);
        clock.switchChunk(Phase.CHUNK_TICK);
        ms(1);
        for (int chunk = 0; chunk < 3; chunk++) {
            clock.switchChunkPart(ChunkPart.SPAWN);
            ms(4);
            Phase outer = clock.pushPhase(Phase.CHUNK_WAIT);
            ms(50);
            clock.popPhase(outer);
            ms(1);
            clock.switchChunkPart(ChunkPart.BLOCKS);
            ms(2);
            clock.switchChunkPart(ChunkPart.REST);
            ms(1);
        }
        clock.switchChunkPart(ChunkPart.TRACK);
        ms(7);
        clock.switchChunk(Phase.CHUNK_UNLOAD);
        ms(9);
        clock.exit();
        clock.end();
        TickPhaseClock.Window w = clock.drainWindow(level);
        assertEquals(15.0, w.chunkPartMs(ChunkPart.SPAWN), 1e-9);
        assertEquals(6.0, w.chunkPartMs(ChunkPart.BLOCKS), 1e-9);
        assertEquals(7.0, w.chunkPartMs(ChunkPart.TRACK), 1e-9);
        assertEquals(4.0, w.chunkPartMs(ChunkPart.REST), 1e-9);
        assertEquals(150.0, w.levelMs(Phase.CHUNK_WAIT), 1e-9);
        double parts = 0;
        for (ChunkPart part : ChunkPart.values()) parts += w.chunkPartMs(part);
        assertEquals(w.levelMs(Phase.CHUNK_TICK), parts, 1e-9);
        assertEquals(194.0, w.totalMs(), 1e-9, "parts are not added to the total again");
    }

    @Test
    @DisplayName("markers and pushes do nothing while the clock is stopped")
    void stoppedClock() {
        clock.switchTo(Phase.ENTITIES);
        ms(5);
        assertNull(clock.pushPhase(Phase.PHYS));
        clock.popPhase(null);
        clock.end();
        assertEquals(0.0, clock.drainWindow(level).totalMs(), 1e-9);
    }

    /** One tick with a second level: 6 ms of it, 4 ms inside a nested physics step. */
    private void tickWithOther(Object other) {
        clock.start();
        clock.enter(level);
        ms(2);
        clock.exit();
        clock.enter(other);
        ms(1);
        Phase outer = clock.pushPhase(Phase.PHYS);
        ms(4);
        clock.popPhase(outer);
        ms(1);
        clock.exit();
        clock.end();
    }

    @Test
    @DisplayName("other levels: whole tick and physics, without touching their own window")
    void drainOthers() {
        Object other = new Object();
        tickWithOther(other);
        tickWithOther(other);

        java.util.List<TickPhaseClock.OtherLevel> others = clock.drainOtherLevels(level);
        assertEquals(1, others.size(), "the asking level is left out");
        assertEquals(other, others.get(0).level());
        assertEquals(12_000_000L, others.get(0).totalNanos());
        assertEquals(8_000_000L, others.get(0).physNanos());

        assertEquals(4.0, clock.drainWindow(other).levelMs(Phase.PHYS), 1e-9, "its own window is still whole");

        tickWithOther(other);
        others = clock.drainOtherLevels(level);
        assertEquals(6_000_000L, others.get(0).totalNanos(), "second call covers only the ticks since the first");
        assertEquals(4_000_000L, others.get(0).physNanos());
    }
}
