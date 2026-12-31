package games.brennan.dungeontrain.client.nap.party;

import net.minecraft.client.server.LanServerPinger;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LanRunFinderTest {

    @Test
    void theRunInTheAnnouncementIsFoundAndVanillaStillReadsTheRest() {
        UUID run = UUID.randomUUID();
        String said = LanServerPinger.createPingString("Sam - World", "5000") + LanRunFinder.mark(run);
        assertTrue(LanRunFinder.announces(said, run));
        assertFalse(LanRunFinder.announces(said, UUID.randomUUID()));
        assertEquals("5000", LanServerPinger.parseAddress(said));
        assertEquals("Sam - World", LanServerPinger.parseMotd(said));
    }
}
