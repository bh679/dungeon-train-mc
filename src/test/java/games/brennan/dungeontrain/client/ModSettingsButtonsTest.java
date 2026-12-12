package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ModSettingsButtonsTest {

    /** Mods whose config Dungeon Train reads (Free Play checks), plus DT itself and its siblings. */
    private static final List<String> NEVER_OFFERED = List.of(
            "dungeontrain", "adventureitemnames", "adventureitemstats", "playermob", "enderchestpersistence",
            "tradeeverything", "farmersdelight", "keeptrim", "dungeonbackup", "dungeontotems", "discordpresence",
            "betternether", "betterend", "biomesoplenty", "wwoo", "deeperdarker", "sable", "weaponmaster_ydm");

    @Test
    @DisplayName("No Mod settings button leads into a config DT checks or into DT and its siblings")
    void curatedListIsClientSideOnly() {
        for (String id : NEVER_OFFERED) {
            assertFalse(ModSettingsButtons.MOD_IDS.contains(id), id + " must not get a settings button");
        }
    }

    @Test
    @DisplayName("Each mod is listed once")
    void noDuplicates() {
        assertEquals(ModSettingsButtons.MOD_IDS.size(), new HashSet<>(ModSettingsButtons.MOD_IDS).size());
    }
}
