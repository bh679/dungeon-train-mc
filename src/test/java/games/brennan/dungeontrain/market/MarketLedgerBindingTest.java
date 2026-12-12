package games.brennan.dungeontrain.market;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The ledger bound to the player files ({@link MarketLedger#admits}) and to the world mark. */
class MarketLedgerBindingTest {

    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    /** One market save as MarketSave does it: stamp, save the player file, then record. */
    private static long save(MarketLedger l, UUID who, long stamped, boolean crashBeforeRecord) {
        long seq = l.nextSeq(who, stamped);
        if (!crashBeforeRecord) {
            l.record(who, seq);
            l.flush();
        }
        return seq;
    }

    @Test
    void aNewPlayerAndAnUpToDatePlayerTrade(@TempDir Path dir) {
        MarketLedger l = MarketLedger.load(dir);
        assertEquals(MarketLedger.Admission.OPEN, l.admits(ALEX, "", 0));
        long s = save(l, ALEX, 0, false);
        assertEquals(MarketLedger.Admission.OPEN, l.admits(ALEX, l.worldId(), s));
        assertEquals(MarketLedger.Admission.OPEN, l.admits(STEVE, "", 0), "a quiet player is never behind");
    }

    @Test
    void aCrashBetweenThePlayerSaveAndTheLedgerLeavesThePlayerAheadAndOpen(@TempDir Path dir) {
        MarketLedger l = MarketLedger.load(dir);
        long s1 = save(l, ALEX, 0, false);
        long s2 = save(l, ALEX, s1, true); // the player file has s2, the ledger still s1
        MarketLedger reloaded = MarketLedger.load(dir);
        assertEquals(s1, reloaded.recorded(ALEX));
        assertEquals(MarketLedger.Admission.OPEN, reloaded.admits(ALEX, reloaded.worldId(), s2));
        assertTrue(reloaded.nextSeq(ALEX, s2) > s2, "the next stamp still rises");
    }

    @Test
    void aPlayerFileOlderThanTheLedgerClosesThatPlayerOnlyAndForGood(@TempDir Path dir) {
        MarketLedger l = MarketLedger.load(dir);
        long old = save(l, ALEX, 0, false);
        long now = save(l, ALEX, old, false);
        long steve = save(l, STEVE, 0, false);
        // The world's backup restored, the newer ledger kept: Alex's file says `old`.
        assertEquals(MarketLedger.Admission.PLAYER_CLOSED, l.admits(ALEX, l.worldId(), old));
        assertEquals(MarketLedger.Admission.PLAYER_CLOSED, MarketLedger.load(dir).admits(ALEX, l.worldId(), now),
            "closing is saved and permanent");
        assertEquals(MarketLedger.Admission.OPEN, l.admits(STEVE, l.worldId(), steve));
        assertFalse(l.isClosed());
    }

    @Test
    void aStrippedPlayerFileWithLedgerHistoryIsClosed(@TempDir Path dir) {
        MarketLedger l = MarketLedger.load(dir);
        save(l, ALEX, 0, false);
        assertEquals(MarketLedger.Admission.PLAYER_CLOSED, l.admits(ALEX, "", 0));
    }

    @Test
    void aPlayerFileStampedByAnotherWorldIsClosed(@TempDir Path dir) {
        MarketLedger l = MarketLedger.load(dir);
        assertEquals(MarketLedger.Admission.PLAYER_CLOSED, l.admits(ALEX, "f".repeat(32), 5));
    }

    @Test
    void aMissingLedgerInAWorldThatTradedBeforeIsClosedNotNew(@TempDir Path dir) throws Exception {
        MarketLedger first = MarketLedger.load(dir, null);
        String id = first.worldId();
        Files.delete(dir.resolve(MarketLedger.FILE));
        MarketLedger again = MarketLedger.load(dir, id);
        assertTrue(again.isClosed());
        assertEquals(id, again.worldId());
        assertEquals(-1, again.next());
        assertTrue(MarketLedger.load(dir, id).isClosed(), "and it stays closed");
    }

    @Test
    void aLedgerFromAnotherWorldIsClosed(@TempDir Path dir) {
        MarketLedger.load(dir, null);
        assertTrue(MarketLedger.load(dir, "e".repeat(32)).isClosed());
    }

    @Test
    void aGenuinelyNewWorldOpens(@TempDir Path dir) {
        MarketLedger l = MarketLedger.load(dir, null);
        assertFalse(l.isClosed());
        assertEquals(1, l.next());
    }

    @Test
    void aLedgerFromBeforeThisVersionLoadsWithNoPlayers(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(MarketLedger.FILE), "{\"worldId\":\"" + "a".repeat(32) + "\",\"counter\":7,\"closed\":false}");
        MarketLedger l = MarketLedger.load(dir, null);
        assertFalse(l.isClosed());
        assertEquals(7, l.counter());
        assertEquals(MarketLedger.Admission.OPEN, l.admits(ALEX, "", 0), "existing players start being stamped");
    }

    @Test
    void sequencesHandedOutRiseEvenWhenASaveFailed(@TempDir Path dir) {
        MarketLedger l = MarketLedger.load(dir);
        long a = l.nextSeq(ALEX, 0); // never recorded
        long b = l.nextSeq(ALEX, 0);
        assertTrue(b > a);
    }
}
