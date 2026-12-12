package games.brennan.dungeontrain.client.shader;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static games.brennan.dungeontrain.client.shader.ShaderWorldCrossfade.NONE;
import static games.brennan.dungeontrain.client.shader.ShaderWorldCrossfade.needsWarm;
import static games.brennan.dungeontrain.client.shader.ShaderWorldCrossfade.recordAfterWarm;
import static games.brennan.dungeontrain.client.shader.ShaderWorldCrossfade.warmWorlds;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static games.brennan.dungeontrain.client.shader.ShaderWorld.World.END;
import static games.brennan.dungeontrain.client.shader.ShaderWorld.World.NETHER;
import static games.brennan.dungeontrain.client.shader.ShaderWorld.World.OVERWORLD;

/** When the Nether and End shader pipelines must be re-warmed, from Iris' pipeline generation. */
final class ShaderWarmGenerationTest {

    @Test
    @DisplayName("nothing warmed yet this session: warm on the first frame")
    void warmsFirstFrame() {
        assertTrue(needsWarm(NONE, 0L));
    }

    @Test
    @DisplayName("same generation as the last warm: the pipelines are still cached, no warm")
    void sameGenerationNoWarm() {
        assertFalse(needsWarm(3L, 3L));
    }

    @Test
    @DisplayName("Iris destroyed its cache (pack change, option change, respawn): warm again")
    void destroyedCacheWarms() {
        assertTrue(needsWarm(3L, 4L));
    }

    @Test
    @DisplayName("generation unreadable: warm once per login, then never again until logout")
    void unreadableGenerationWarmsOnce() {
        assertTrue(needsWarm(NONE, -1L));
        assertFalse(needsWarm(-1L, -1L));
    }

    @Test
    @DisplayName("warm finished under the same generation: record it as warmed")
    void recordsStableGeneration() {
        assertEquals(5L, recordAfterWarm(5L, 5L));
    }

    @Test
    @DisplayName("Iris dropped its cache mid-warm: record nothing, so the next frame warms again")
    void cacheDroppedMidWarmRecordsNone() {
        assertEquals(NONE, recordAfterWarm(5L, 6L));
        assertTrue(needsWarm(recordAfterWarm(5L, 6L), 6L));
    }

    @Test
    @DisplayName("settled in the Overworld: warm the Nether and End, the frame itself renders the Overworld")
    void overworldWarmsNetherAndEnd() {
        assertEquals(List.of(NETHER, END), warmWorlds(OVERWORLD));
    }

    @Test
    @DisplayName("settled in a Nether band: the Overworld is warmed too, so the band exit does not pay its first frame")
    void netherBandWarmsOverworld() {
        assertEquals(List.of(OVERWORLD, END), warmWorlds(NETHER));
    }

    @Test
    @DisplayName("settled in an End band: the Overworld and Nether are warmed")
    void endBandWarmsOverworldAndNether() {
        assertEquals(List.of(OVERWORLD, NETHER), warmWorlds(END));
    }
}
