package games.brennan.dungeontrain.cheat;

import games.brennan.dungeontrain.builder.BuilderWorldLayout;
import games.brennan.dungeontrain.editor.EditorWorldLayout;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The decision table behind {@link WorldSettingsIntegrity}: which game rules and
 * {@code server.properties} fields make a world easier than Dungeon Train is balanced for. The taint
 * is permanent, so the clean side matters as much as the tainting one.
 */
class WorldSettingsIntegrityTest {

    /** A rule reader answering every rule with vanilla's default, except the overrides given. */
    private static String firstEasier(Map<String, Boolean> overrides) {
        return WorldSettingsIntegrity.firstEasierRule(key -> overrides.getOrDefault(key.getId(),
            !key.getId().equals(GameRules.RULE_DISABLE_RAIDS.getId())));
    }

    @Test
    @DisplayName("vanilla defaults are clean")
    void defaultsClean() {
        assertNull(firstEasier(Map.of()));
    }

    @Test
    @DisplayName("each watched rule on its easier side taints, named by its id")
    void easierRulesTaint() {
        assertEquals("fallDamage", firstEasier(Map.of("fallDamage", false)));
        assertEquals("doMobSpawning", firstEasier(Map.of("doMobSpawning", false)));
        assertEquals("mobGriefing", firstEasier(Map.of("mobGriefing", false)));
        assertEquals("disableRaids", firstEasier(Map.of("disableRaids", true)));
        assertEquals("doInsomnia", firstEasier(Map.of("doInsomnia", false)));
    }

    @Test
    @DisplayName("cosmetic, chat and DT-owned rules are never watched")
    void unwatchedRulesClean() {
        for (String id : new String[] {"doDaylightCycle", "doWeatherCycle", "doImmediateRespawn",
                "announceAdvancements", "naturalRegeneration", "keepInventory", "doTraderSpawning"}) {
            assertNull(firstEasier(Map.of(id, false)), id);
            assertNull(firstEasier(Map.of(id, true)), id);
        }
    }

    @Test
    @DisplayName("server.properties: no monsters or a creative/spectator default mode taint")
    void serverProperties() {
        assertNull(WorldSettingsIntegrity.easierServerSetting(true, GameType.SURVIVAL));
        assertNull(WorldSettingsIntegrity.easierServerSetting(true, GameType.ADVENTURE));
        assertEquals("spawn-monsters", WorldSettingsIntegrity.easierServerSetting(false, GameType.SURVIVAL));
        assertEquals("gamemode", WorldSettingsIntegrity.easierServerSetting(true, GameType.CREATIVE));
        assertEquals("gamemode", WorldSettingsIntegrity.easierServerSetting(true, GameType.SPECTATOR));
    }

    @Test
    @DisplayName("quiet-world exemption follows the dimension type or perf mode, never a world name")
    void quietWorldByTypeOnly() {
        ResourceKey<DimensionType> overworld = BuiltinDimensionTypes.OVERWORLD;
        assertFalse(WorldSettingsIntegrity.isQuietWorld(false, overworld::equals));
        assertTrue(WorldSettingsIntegrity.isQuietWorld(false, EditorWorldLayout.EDITOR_DIMENSION_TYPE::equals));
        assertTrue(WorldSettingsIntegrity.isQuietWorld(false, BuilderWorldLayout.BUILDER_DIMENSION_TYPE::equals));
        assertTrue(WorldSettingsIntegrity.isQuietWorld(true, overworld::equals));
    }
}
