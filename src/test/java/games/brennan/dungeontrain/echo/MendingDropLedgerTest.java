package games.brennan.dungeontrain.echo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Used echoes are remembered across restarts, and a damaged file costs only its bad lines. */
final class MendingDropLedgerTest {

    private static final String A = "0123456789abcdef0123456789abcdef";
    private static final String B = "ffffffffffffffffffffffffffffffff";

    @Test
    void remembersAcrossRestarts(@TempDir Path dir) {
        Path file = dir.resolve("stats/echo-mending.txt");
        MendingDropLedger ledger = new MendingDropLedger(file);
        assertFalse(ledger.isUsed(A));
        assertTrue(ledger.markUsed(A));
        assertFalse(ledger.markUsed(A));
        MendingDropLedger later = new MendingDropLedger(file);
        assertTrue(later.isUsed(A));
        assertFalse(later.isUsed(B));
    }

    @Test
    void aCutShortLineDoesNotSwallowTheNext(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("echo-mending.txt");
        Files.writeString(file, A + "\n" + B.substring(0, 9));
        new MendingDropLedger(file).markUsed(B);
        MendingDropLedger later = new MendingDropLedger(file);
        assertTrue(later.isUsed(A));
        assertTrue(later.isUsed(B));
    }
}
