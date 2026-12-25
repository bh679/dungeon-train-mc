package games.brennan.dungeontrain.loot;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VaultFindHoldersTest {

    @Test
    void aCarrierIsReportedOnceAndAgainAfterAHandOver() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        assertTrue(VaultFindHolders.shouldReport(null, a));
        assertFalse(VaultFindHolders.shouldReport(a, a));
        assertTrue(VaultFindHolders.shouldReport(a, b));
    }
}
