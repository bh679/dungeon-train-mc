package games.brennan.dungeontrain.client.constellation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which of Dungeon Train's skybox skies sink onto a carpet (the sinking itself is tested in Dungeon Perks). */
class ConstellationCarpetSinkTest {

    @Test
    void cosmicCarpetAndEngineStarBothDrawDown() {
        assertTrue(games.brennan.dungeontrain.block.SkyboxSky.CONSTELLATION.sinksOntoShortBlocks());
        assertTrue(games.brennan.dungeontrain.block.SkyboxSky.ENGINE_STAR.sinksOntoShortBlocks(), "the 3D view's window sits on a carpet too");
        for (games.brennan.dungeontrain.block.SkyboxSky sky : games.brennan.dungeontrain.block.SkyboxSky.values()) {
            if (sky == games.brennan.dungeontrain.block.SkyboxSky.CONSTELLATION
                || sky == games.brennan.dungeontrain.block.SkyboxSky.ENGINE_STAR) continue;
            assertFalse(sky.sinksOntoShortBlocks(), sky.name());
        }
    }
}
