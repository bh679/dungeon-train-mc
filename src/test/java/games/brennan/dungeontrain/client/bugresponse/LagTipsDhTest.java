package games.brennan.dungeontrain.client.bugresponse;

import games.brennan.dungeontrain.client.bugresponse.LagTips.DhState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The Distant Horizons lag tip only offers "Turn off DH" while DH is actually drawing. */
class LagTipsDhTest {

    @Test
    void notInstalledIsAbsentWhateverTheSwitchSays() {
        assertEquals(DhState.ABSENT, LagTips.dhState(false, null));
        assertEquals(DhState.ABSENT, LagTips.dhState(false, true));
    }

    @Test
    void installedWithRenderingOffStandsDown() {
        assertEquals(DhState.RENDERING_OFF, LagTips.dhState(true, false));
    }

    @Test
    void installedAndRenderingIsTheBiggestCost() {
        assertEquals(DhState.RENDERING_ON, LagTips.dhState(true, true));
    }

    @Test
    void unreadableSwitchKeepsTheTip() {
        assertEquals(DhState.RENDERING_ON, LagTips.dhState(true, null));
    }
}
