package games.brennan.dungeontrain.echo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** Echo kills are counted across restarts, and a damaged file costs only its bad lines. */
final class EchoKillLedgerTest {

    private static final String A = "0123456789abcdef0123456789abcdef";
    private static final String B = "ffffffffffffffffffffffffffffffff";

    @Test
    void countsAcrossRestarts(@TempDir Path dir) {
        Path file = dir.resolve("stats/echo-kills.txt");
        EchoKillLedger ledger = new EchoKillLedger(file);
        assertEquals(0, ledger.kills(A));
        ledger.addKill(A);
        ledger.addKill(A);
        ledger.addKill(B);
        assertEquals(2, ledger.kills(A));
        EchoKillLedger later = new EchoKillLedger(file);
        assertEquals(2, later.kills(A));
        assertEquals(1, later.kills(B));
    }

    @Test
    void aDamagedLineCostsOnlyItself(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("echo-kills.txt");
        Files.writeString(file, A + "\nnot a key\n" + B.substring(0, 9));
        new EchoKillLedger(file).addKill(A);
        EchoKillLedger later = new EchoKillLedger(file);
        assertEquals(2, later.kills(A));
        assertEquals(0, later.kills(B));
    }

    @Test
    void worldsThatPlayApartHaveTheirOwnFile() {
        assertNotEquals(EchoKillLedger.fileName(null), EchoKillLedger.fileName("servertest"));
    }
}
