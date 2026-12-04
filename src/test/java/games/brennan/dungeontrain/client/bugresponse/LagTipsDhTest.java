package games.brennan.dungeontrain.client.bugresponse;

import games.brennan.dungeontrain.client.bugresponse.LagTips.DhState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The Distant Horizons lag tip gives the advice that fits what DH is doing. */
class LagTipsDhTest {

    @Test
    void notInstalledIsAbsentWhateverTheSettingsSay() {
        assertEquals(DhState.ABSENT, LagTips.dhState(false, null, null));
        assertEquals(DhState.ABSENT, LagTips.dhState(false, true, false));
    }

    @Test
    void drawingIsRenderingOnWhateverGenerationSays() {
        assertEquals(DhState.RENDERING_ON, LagTips.dhState(true, true, false));
        assertEquals(DhState.RENDERING_ON, LagTips.dhState(true, true, true));
    }

    @Test
    void renderingOffButStillGenerating() {
        assertEquals(DhState.GENERATING, LagTips.dhState(true, false, false));
    }

    @Test
    void renderingAndGenerationBothOffLeavesOnlyBackgroundWork() {
        assertEquals(DhState.BACKGROUND_ONLY, LagTips.dhState(true, false, true));
    }

    @Test
    void unreadableSettingsCountAsDhDefaults() {
        assertEquals(DhState.RENDERING_ON, LagTips.dhState(true, null, null));
        assertEquals(DhState.GENERATING, LagTips.dhState(true, false, null));
    }
}
