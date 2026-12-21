package games.brennan.dungeontrain.trainperks.builder;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BonusBlocksLedgerTest {

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    @Test
    @DisplayName("A share counts only once the chest is touched, and only once")
    void countsWhenTouched() {
        BonusBlocksLedger<String> ledger = new BonusBlocksLedger<>();
        ledger.put("car", A);
        assertTrue(ledger.isWaiting("car", A));
        assertFalse(ledger.settle("car", A));
        ledger.touch("car");
        assertTrue(ledger.settle("car", A));
        assertFalse(ledger.settle("car", A));
        assertFalse(ledger.isWaiting("car", A));
    }

    @Test
    @DisplayName("Everyone with a share in a touched chest has had it, even one who was away")
    void countsForEveryHolder() {
        BonusBlocksLedger<String> ledger = new BonusBlocksLedger<>();
        ledger.put("car", A);
        ledger.put("car", B);
        ledger.touch("car");
        assertTrue(ledger.settle("car", A));
        assertTrue(ledger.settle("car", B));
    }

    @Test
    @DisplayName("A carriage that is gone, or a life that ended, leaves nothing waiting")
    void forgets() {
        BonusBlocksLedger<String> ledger = new BonusBlocksLedger<>();
        ledger.put("gone", A);
        ledger.put("here", A);
        ledger.keepOnly("here"::equals);
        assertFalse(ledger.isWaiting("gone", A));
        assertTrue(ledger.isWaiting("here", A));
        ledger.forgetPlayer(A);
        assertFalse(ledger.isWaiting("here", A));
    }
}
