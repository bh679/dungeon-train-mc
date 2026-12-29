package games.brennan.dungeontrain.editor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The scheduling core of {@link EditorStampQueue}: budgeting, replacement, flushing and failure
 * isolation. The tick handler itself reads a {@link net.minecraft.server.level.ServerLevel} and is
 * verified in-game (Gate 2); everything here is the pure half, driven by a fake clock.
 */
final class EditorStampQueueTest {

    private final AtomicLong nanos = new AtomicLong();
    private final List<String> ran = new ArrayList<>();

    @BeforeEach
    void fakeClock() {
        EditorStampQueue.resetForTest();
        EditorStampQueue.setClock(nanos::get);
    }

    @AfterEach
    void realClock() {
        EditorStampQueue.resetForTest();
    }

    /** A job that records itself and advances the fake clock by {@code costNanos}. */
    private EditorStampQueue.Job job(String label, long costNanos) {
        return new EditorStampQueue.Job(label, () -> {
            ran.add(label);
            nanos.addAndGet(costNanos);
        });
    }

    @Test
    @DisplayName("a tick runs jobs until the budget is spent, then stops")
    void budgetStopsTheTick() {
        EditorStampQueue.start(List.of(job("a", 5), job("b", 5), job("c", 5), job("d", 5)), "test");
        int ran1 = EditorStampQueue.runSome(10);
        assertEquals(2, ran1);
        assertEquals(List.of("a", "b"), ran);
        assertTrue(EditorStampQueue.isBusy());
        assertEquals(2, EditorStampQueue.done());
        assertEquals(4, EditorStampQueue.total());
    }

    @Test
    @DisplayName("at least one job runs per tick even when a single job blows the budget")
    void alwaysMakesProgress() {
        EditorStampQueue.start(List.of(job("slow", 1_000), job("next", 1)), "test");
        assertEquals(1, EditorStampQueue.runSome(10));
        assertEquals(List.of("slow"), ran);
        assertEquals(1, EditorStampQueue.runSome(10));
        assertEquals(List.of("slow", "next"), ran);
        assertFalse(EditorStampQueue.isBusy());
    }

    @Test
    @DisplayName("start replaces an in-flight queue — the old jobs never run")
    void startReplaces() {
        EditorStampQueue.start(List.of(job("old1", 1), job("old2", 1)), "first");
        EditorStampQueue.runSome(0);
        EditorStampQueue.start(List.of(job("new1", 1)), "second");
        EditorStampQueue.flush();
        assertEquals(List.of("old1", "new1"), ran);
        assertEquals(1, EditorStampQueue.total());
    }

    @Test
    @DisplayName("cancel drops everything queued")
    void cancelDrops() {
        EditorStampQueue.start(List.of(job("a", 1), job("b", 1)), "test");
        EditorStampQueue.cancel();
        assertFalse(EditorStampQueue.isBusy());
        assertEquals(0, EditorStampQueue.runSome(Long.MAX_VALUE));
        assertTrue(ran.isEmpty());
    }

    @Test
    @DisplayName("flush runs the rest now, and is a no-op from inside a job")
    void flushRunsRestAndIsReentrantSafe() {
        EditorStampQueue.start(List.of(
            job("a", 1),
            new EditorStampQueue.Job("b-flushes", () -> {
                ran.add("b");
                EditorStampQueue.flush();   // a whole-kind restamp inside a job: must not recurse
                ran.add("b-after");
            }),
            job("c", 1)), "test");
        EditorStampQueue.runSome(0);   // just "a"
        EditorStampQueue.flush();
        assertEquals(List.of("a", "b", "b-after", "c"), ran);
        assertFalse(EditorStampQueue.isBusy());
    }

    @Test
    @DisplayName("a failing job is skipped and the rest still run")
    void failureIsIsolated() {
        EditorStampQueue.start(List.of(
            job("a", 1),
            new EditorStampQueue.Job("boom", () -> { throw new IllegalStateException("bad template"); }),
            job("c", 1)), "test");
        EditorStampQueue.flush();
        assertEquals(List.of("a", "c"), ran);
        assertEquals(3, EditorStampQueue.done());
        assertFalse(EditorStampQueue.isBusy());
    }

    @Test
    @DisplayName("an empty queue is not busy and ticks are free")
    void emptyQueue() {
        EditorStampQueue.start(List.of(), "nothing");
        assertFalse(EditorStampQueue.isBusy());
        assertEquals(0, EditorStampQueue.runSome(10));
    }

    private static net.minecraft.world.level.levelgen.structure.BoundingBox box(int x) {
        return new net.minecraft.world.level.levelgen.structure.BoundingBox(x, 229, 0, x + 9, 240, 9);
    }

    private EditorStampQueue.Job erase(String label, net.minecraft.world.level.levelgen.structure.BoundingBox at) {
        return new EditorStampQueue.Job(label, () -> ran.add(label), at);
    }

    private EditorStampQueue.Job stamp(String label, net.minecraft.world.level.levelgen.structure.BoundingBox at) {
        return EditorStampQueue.Job.stamp(label, () -> ran.add(label), at);
    }

    @Test
    @DisplayName("bringForward runs the plot's own jobs and the unknown ones now, in order, and leaves the rest")
    void bringForwardRunsOnlyWhatThePlotNeeds() {
        EditorStampQueue.start(List.of(
            erase("erase-far", box(100)),
            erase("erase-under", box(45)),          // overlaps the plot at 40..49
            new EditorStampQueue.Job("sweep", () -> ran.add("sweep")),
            stamp("stamp-a", box(20)),
            stamp("stamp-target", box(40)),
            stamp("stamp-b", box(60))), "test");

        assertTrue(EditorStampQueue.bringForward(box(40)));
        assertEquals(List.of("erase-under", "sweep", "stamp-target"), ran);
        assertTrue(EditorStampQueue.isBusy());
        assertEquals(3, EditorStampQueue.done());
        assertEquals(6, EditorStampQueue.total());

        EditorStampQueue.flush();
        assertEquals(List.of("erase-under", "sweep", "stamp-target", "erase-far", "stamp-a", "stamp-b"), ran);
        assertFalse(EditorStampQueue.isBusy());
        assertEquals(6, EditorStampQueue.done());
    }

    @Test
    @DisplayName("a plot brought forward is not stamped again by the ticks that follow")
    void broughtForwardJobsAreSkippedByTicks() {
        EditorStampQueue.start(List.of(stamp("a", box(0)), stamp("b", box(20)), stamp("c", box(40))), "test");
        assertTrue(EditorStampQueue.bringForward(box(20)));
        assertEquals(1, EditorStampQueue.runSome(0));
        assertEquals(1, EditorStampQueue.runSome(0));
        assertEquals(0, EditorStampQueue.runSome(0));
        assertEquals(List.of("b", "a", "c"), ran);
    }

    @Test
    @DisplayName("bringForward says no when the plot was not waiting, so the caller stamps it")
    void bringForwardFalseWhenNotWaiting() {
        EditorStampQueue.start(List.of(stamp("a", box(0)), stamp("b", box(20))), "test");
        EditorStampQueue.runSome(0);                                   // "a" done
        assertFalse(EditorStampQueue.bringForward(box(0)));            // already stamped
        assertFalse(EditorStampQueue.bringForward(box(500)));          // never queued
        assertFalse(EditorStampQueue.bringForward(null));
        assertEquals(List.of("a"), ran);
        EditorStampQueue.flush();
        assertFalse(EditorStampQueue.bringForward(box(20)));           // nothing queued any more
    }

    @Test
    @DisplayName("an erase under the plot does not count as its stamp, nor does a neighbour's stamp")
    void bringForwardTrueOnlyForThePlotsOwnStamp() {
        EditorStampQueue.start(List.of(erase("erase", box(40)), stamp("neighbour", box(45))), "test");
        assertFalse(EditorStampQueue.bringForward(box(40)));
        assertEquals(List.of("erase", "neighbour"), ran);
    }

    @Test
    @DisplayName("a stamp that fails when brought forward is reported as not stamped")
    void bringForwardFailedStamp() {
        EditorStampQueue.start(List.of(
            EditorStampQueue.Job.stamp("boom", () -> { throw new IllegalStateException("bad template"); }, box(40)),
            stamp("other", box(80))), "test");
        assertFalse(EditorStampQueue.bringForward(box(40)));
        assertEquals(1, EditorStampQueue.done());
        EditorStampQueue.flush();
        assertEquals(List.of("other"), ran);
    }

    @Test
    @DisplayName("bringForward from inside a job is a no-op")
    void bringForwardIsReentrantSafe() {
        boolean[] inner = {true};
        EditorStampQueue.start(List.of(
            new EditorStampQueue.Job("outer", () -> inner[0] = EditorStampQueue.bringForward(box(40))),
            stamp("target", box(40))), "test");
        EditorStampQueue.runSome(0);
        assertFalse(inner[0]);
        assertTrue(ran.isEmpty());
        EditorStampQueue.flush();
        assertEquals(List.of("target"), ran);
    }

    @Test
    @DisplayName("partitionOverlapping pulls out the jobs whose footprint touches the box, keeping order")
    void partitionOverlapping() {
        var head = new net.minecraft.world.level.levelgen.structure.BoundingBox(-1, 229, -1, 10, 240, 8);
        var under = new EditorStampQueue.Job("under", () -> {},
            new net.minecraft.world.level.levelgen.structure.BoundingBox(5, 229, 5, 30, 240, 30));
        var far = new EditorStampQueue.Job("far", () -> {},
            new net.minecraft.world.level.levelgen.structure.BoundingBox(100, 229, 100, 130, 240, 130));
        var unknown = new EditorStampQueue.Job("unknown", () -> {});
        var edge = new EditorStampQueue.Job("edge", () -> {},
            new net.minecraft.world.level.levelgen.structure.BoundingBox(10, 229, 8, 20, 240, 20));

        EditorStampQueue.Partition split = EditorStampQueue.partitionOverlapping(List.of(far, under, unknown, edge), head);
        assertEquals(List.of("under", "edge"), split.overlapping().stream().map(EditorStampQueue.Job::label).toList());
        assertEquals(List.of("far", "unknown"), split.rest().stream().map(EditorStampQueue.Job::label).toList());
    }

    @Test
    @DisplayName("partitionOverlapping with no box queues everything")
    void partitionOverlappingNoBox() {
        var a = new EditorStampQueue.Job("a", () -> {},
            new net.minecraft.world.level.levelgen.structure.BoundingBox(0, 0, 0, 1, 1, 1));
        EditorStampQueue.Partition split = EditorStampQueue.partitionOverlapping(List.of(a), null);
        assertTrue(split.overlapping().isEmpty());
        assertEquals(1, split.rest().size());
    }
}
