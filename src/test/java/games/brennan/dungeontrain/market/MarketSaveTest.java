package games.brennan.dungeontrain.market;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link MarketSave#commit}: the ledger only ever hears of a sequence whose player file is on disk. */
class MarketSaveTest {

    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000a1e7");

    @Test
    void recordsOnlyAfterThePlayerFileIsWritten(@TempDir Path dir) {
        MarketLedger l = MarketLedger.load(dir);
        long seq = l.nextSeq(ALEX, 0);
        List<Long> seenDuringWrite = new ArrayList<>();
        assertTrue(MarketSave.commit(l, ALEX, seq, () -> seenDuringWrite.add(l.recorded(ALEX))));
        assertEquals(List.of(0L), seenDuringWrite, "nothing recorded while the player file is being written");
        l.next(); // carries the record to disk, as every relay call does
        assertEquals(seq, MarketLedger.load(dir).recorded(ALEX));
    }

    @Test
    void aFailedWriteRecordsNothingAndAnswersFalse(@TempDir Path dir) {
        MarketLedger l = MarketLedger.load(dir);
        long seq = l.nextSeq(ALEX, 0);
        assertFalse(MarketSave.commit(l, ALEX, seq, () -> { throw new IllegalStateException("disk full"); }),
            "false: open rolls the escrow back, a collect does not ack");
        l.next();
        assertEquals(0, MarketLedger.load(dir).recorded(ALEX));
    }

    @Test
    void aClosedOrMissingLedgerStillWritesAndRecordsNothing(@TempDir Path dir) {
        MarketLedger l = MarketLedger.load(dir);
        l.close(Duration.ofSeconds(1));
        int[] writes = {0};
        // MarketSave.now passes seq 0 when the ledger is closed: the file is written, the closed ledger untouched.
        assertTrue(MarketSave.commit(l, ALEX, 0, () -> writes[0]++));
        assertTrue(MarketSave.commit(null, ALEX, 0, () -> writes[0]++));
        assertEquals(2, writes[0]);
        assertEquals(0, MarketLedger.load(dir).recorded(ALEX), "nothing lands in the next world's file");
    }
}
