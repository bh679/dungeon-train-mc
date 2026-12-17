package games.brennan.dungeontrain.market;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketLedgerTest {

    @Test
    void counterIsSavedOnEveryBumpAndSurvivesReload(@TempDir Path dir) {
        MarketLedger a = MarketLedger.load(dir);
        assertEquals(1, a.next());
        assertEquals(2, a.next());
        MarketLedger b = MarketLedger.load(dir);
        assertEquals(a.worldId(), b.worldId());
        assertEquals(2, b.counter(), "a crash right after a bump must not roll the counter back");
        assertEquals(3, b.next());
    }

    @Test
    void closedStaysClosed(@TempDir Path dir) {
        MarketLedger a = MarketLedger.load(dir);
        a.markClosed();
        assertEquals(-1, a.next());
        assertTrue(MarketLedger.load(dir).isClosed());
    }

    @Test
    void aCopiedOlderLedgerIsBehind(@TempDir Path dir, @TempDir Path backup) throws Exception {
        MarketLedger live = MarketLedger.load(dir);
        live.next();
        Files.copy(dir.resolve(MarketLedger.FILE), backup.resolve(MarketLedger.FILE));
        live.next();
        live.next();
        MarketLedger restored = MarketLedger.load(backup);
        assertEquals(live.worldId(), restored.worldId(), "a backup keeps the world id");
        assertTrue(restored.counter() < live.counter(), "and its counter is behind: the relay closes it");
    }

    @Test
    void unreadableLedgerClosesTheMarketRatherThanStartingOver(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(MarketLedger.FILE), "{not json");
        MarketLedger l = MarketLedger.load(dir);
        assertTrue(l.isClosed());
        assertEquals(-1, l.next());
    }

    @Test
    void freshWorldGetsARandomId(@TempDir Path a, @TempDir Path b) {
        String x = MarketLedger.load(a).worldId();
        assertTrue(x.matches("[0-9a-f]{32}"));
        assertFalse(x.equals(MarketLedger.load(b).worldId()));
    }

    // ---- the disk write off the server thread --------------------------------------------------

    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID BEA = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    /** A background writer the test runs by hand. */
    private static final class HeldWriter implements Executor {
        final Deque<Runnable> queued = new ArrayDeque<>();

        @Override
        public void execute(Runnable r) {
            queued.add(r);
        }

        void runAll() {
            while (!queued.isEmpty()) queued.poll().run();
        }
    }

    @Test
    void recordLeavesTheWriteToTheBackgroundWriter(@TempDir Path dir) {
        HeldWriter w = new HeldWriter();
        MarketLedger l = MarketLedger.load(dir, null, w);
        l.record(ALEX, l.nextSeq(ALEX, 0));
        assertEquals(0, MarketLedger.load(dir).recorded(ALEX), "nothing written on the caller's thread");
        w.runAll();
        assertEquals(1, MarketLedger.load(dir).recorded(ALEX));
    }

    @Test
    void theRelayNeverHearsOfATradeTheLedgerHasNotWritten(@TempDir Path dir) {
        // MarketSave records, then the escrow goes out through MarketClient.mutate, which calls next()
        // first. next() must carry the recorded sequence to disk itself, writer or no writer.
        HeldWriter w = new HeldWriter();
        MarketLedger l = MarketLedger.load(dir, null, w);
        long seq = l.nextSeq(ALEX, 0);
        l.record(ALEX, seq);
        assertTrue(l.next() > 0);
        assertEquals(seq, MarketLedger.load(dir).recorded(ALEX), "on disk before the request leaves");
    }

    @Test
    void aLateOlderSnapshotNeverReplacesANewerOne(@TempDir Path dir) {
        HeldWriter w = new HeldWriter();
        MarketLedger l = MarketLedger.load(dir, null, w);
        l.record(ALEX, l.nextSeq(ALEX, 0)); // queued, version n
        long c = l.next();                  // version n+1, written now
        w.runAll();                         // the queued write finds nothing newer to do
        MarketLedger back = MarketLedger.load(dir);
        assertEquals(c, back.counter());
        assertEquals(1, back.recorded(ALEX));
    }

    @Test
    void aClosedLedgerNeverWritesAgain(@TempDir Path dir) throws Exception {
        HeldWriter w = new HeldWriter();
        MarketLedger l = MarketLedger.load(dir, null, w);
        l.next();
        // A stuck writer: close times out, and the world is reopened with a new ledger.
        l.close(Duration.ofMillis(50));
        String before = Files.readString(dir.resolve(MarketLedger.FILE));
        MarketLedger reopened = MarketLedger.load(dir);
        reopened.next();
        reopened.next();
        String reopenedState = Files.readString(dir.resolve(MarketLedger.FILE));
        l.record(ALEX, l.nextSeq(ALEX, 0));
        w.runAll(); // the old instance's late writes land now
        assertEquals(reopenedState, Files.readString(dir.resolve(MarketLedger.FILE)),
            "the old ledger may not overwrite the reopened world's file");
        assertTrue(!before.equals(reopenedState));
        assertEquals(-1, l.next(), "and its counter can't be used");
    }

    @Test
    void closeWritesWhatIsWaiting(@TempDir Path dir) {
        MarketLedger l = MarketLedger.load(dir);
        l.record(ALEX, l.nextSeq(ALEX, 0));
        l.close(Duration.ofSeconds(2));
        assertEquals(1, MarketLedger.load(dir).recorded(ALEX));
    }

    @Test
    void closeNeverWaitsOnAStuckWriteAndThatWriteNeverLands(@TempDir Path dir) throws Exception {
        MarketLedger l = MarketLedger.load(dir);
        l.next();
        String before = Files.readString(dir.resolve(MarketLedger.FILE));
        java.util.concurrent.CountDownLatch onDisk = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        l.beforeMoveHook = () -> {
            onDisk.countDown();
            try {
                release.await(10, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        l.record(ALEX, l.nextSeq(ALEX, 0)); // the background writer sticks in the disk
        assertTrue(onDisk.await(5, java.util.concurrent.TimeUnit.SECONDS));
        long t = System.nanoTime();
        l.close(Duration.ofMillis(100));
        long ms = (System.nanoTime() - t) / 1_000_000;
        assertTrue(ms < 2_000, "close returned after " + ms + " ms");
        release.countDown();
        l.flush(); // waits for the stuck write to finish
        assertEquals(before, Files.readString(dir.resolve(MarketLedger.FILE)), "the late write was dropped");
    }

    private static Runnable park(java.util.concurrent.CountDownLatch reached, java.util.concurrent.CountDownLatch release) {
        return () -> {
            reached.countDown();
            try {
                release.await(10, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
    }

    @Test
    void aStuckOldWriteNeverMixesIntoTheNextLedgersFile(@TempDir Path dir) throws Exception {
        MarketLedger old = MarketLedger.load(dir);
        old.next();
        var oldStuck = new java.util.concurrent.CountDownLatch(1);
        var oldGo = new java.util.concurrent.CountDownLatch(1);
        old.beforeWriteHook = park(oldStuck, oldGo);
        old.record(ALEX, old.nextSeq(ALEX, 0)); // the disk stalls before its tmp file is written
        assertTrue(oldStuck.await(5, java.util.concurrent.TimeUnit.SECONDS));
        old.close(Duration.ofMillis(100));

        // The world is reopened in the same game; its write reaches the disk, then waits to move.
        MarketLedger next = MarketLedger.load(dir);
        var nextReady = new java.util.concurrent.CountDownLatch(1);
        var nextGo = new java.util.concurrent.CountDownLatch(1);
        next.beforeMoveHook = park(nextReady, nextGo);
        next.record(BEA, next.nextSeq(BEA, 0));
        assertTrue(nextReady.await(5, java.util.concurrent.TimeUnit.SECONDS));

        oldGo.countDown(); // the old write wakes and writes its tmp now
        old.flush();
        nextGo.countDown();
        next.flush();

        MarketLedger reread = MarketLedger.load(dir);
        assertEquals(1, reread.recorded(BEA), "the next ledger's own state landed");
        assertEquals(0, reread.recorded(ALEX), "nothing of the old ledger's late write");
        try (var files = Files.list(dir)) {
            assertTrue(files.noneMatch(f -> f.getFileName().toString().endsWith(".tmp")), "no tmp left behind");
        }
        next.close(Duration.ofSeconds(2));
    }

    @Test
    void closeReturnsWhileAMoveIsStuck(@TempDir Path dir) throws Exception {
        MarketLedger l = MarketLedger.load(dir);
        var stuck = new java.util.concurrent.CountDownLatch(1);
        var go = new java.util.concurrent.CountDownLatch(1);
        l.insideMoveHook = park(stuck, go);
        l.record(ALEX, l.nextSeq(ALEX, 0)); // stuck inside the move lock
        assertTrue(stuck.await(5, java.util.concurrent.TimeUnit.SECONDS));
        long t = System.nanoTime();
        l.close(Duration.ofMillis(100));
        long ms = (System.nanoTime() - t) / 1_000_000;
        go.countDown();
        l.flush(); // waits for the stuck write to finish, or it races JUnit deleting the temp folder
        assertTrue(ms < 3_000, "close returned after " + ms + " ms");
    }
}
