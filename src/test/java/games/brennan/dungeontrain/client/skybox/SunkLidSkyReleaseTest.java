package games.brennan.dungeontrain.client.skybox;

import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When the lid plane's depth is let go: only under an open perk sky, where the plane was drawn. */
final class SunkLidSkyReleaseTest {

    @Test
    @DisplayName("sky open over the plane, with a stencil: released")
    void released() {
        assertTrue(SunkLidSkyRelease.wanted(true, true, true));
    }

    @Test
    @DisplayName("sky closed: the plane keeps its depth")
    void skyClosed() {
        assertFalse(SunkLidSkyRelease.wanted(false, true, true));
    }

    @Test
    @DisplayName("no plane this frame: nothing to release")
    void noPlane() {
        assertFalse(SunkLidSkyRelease.wanted(true, false, true));
    }

    @Test
    @DisplayName("no stencil: its pixels cannot be told apart, so the plane stays")
    void noStencil() {
        assertFalse(SunkLidSkyRelease.wanted(true, true, false));
    }

    @Test
    @DisplayName("same stage as the perk sky: after the weather, or after the level under a shader pack")
    void stage() {
        assertSame(RenderLevelStageEvent.Stage.AFTER_WEATHER, SunkLidSkyRelease.stage(false));
        assertSame(RenderLevelStageEvent.Stage.AFTER_LEVEL, SunkLidSkyRelease.stage(true));
    }
}
