package games.brennan.dungeontrain.echo;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static games.brennan.dungeontrain.echo.HackedEchoItems.Verdict.ALLOW;
import static games.brennan.dungeontrain.echo.HackedEchoItems.Verdict.CLAIM;
import static games.brennan.dungeontrain.echo.HackedEchoItems.Verdict.KEEP;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The one-drop rule for flagged items in echoes, as a pure table. */
class HackedEchoItemsTest {

    @AfterEach
    void reset() {
        HackedEchoItems.installKeyFunction(null);
    }

    @Test
    void unflaggedItemsAlwaysLeave() {
        for (boolean death : new boolean[]{false, true}) {
            for (boolean relay : new boolean[]{false, true}) {
                assertEquals(ALLOW, HackedEchoItems.verdict(false, death, relay));
            }
        }
    }

    @Test
    void flaggedItemNeverLeavesALivingEcho() {
        assertEquals(KEEP, HackedEchoItems.verdict(true, false, true));
        assertEquals(KEEP, HackedEchoItems.verdict(true, false, false));
    }

    @Test
    void onlyARelayEchoMayClaimAtDeath() {
        assertEquals(CLAIM, HackedEchoItems.verdict(true, true, true));
        assertEquals(KEEP, HackedEchoItems.verdict(true, true, false));
    }

    @Test
    void keyOfNullOrEmptyIsNothingEvenWithAGreedyKeyFunction() {
        HackedEchoItems.installKeyFunction(stack -> Optional.of("abc"));
        assertTrue(HackedEchoItems.key(null).isEmpty());
    }

    @Test
    void relayEchoOfNullIsEmpty() {
        assertTrue(HackedEchoItems.relayEcho(null).isEmpty());
    }
}
