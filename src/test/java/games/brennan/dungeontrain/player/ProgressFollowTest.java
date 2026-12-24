package games.brennan.dungeontrain.player;

import games.brennan.dungeontrain.backup.PlayerProgressSnapshot;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When a player is asked about, and which profiles of the relay's list may be added. */
class ProgressFollowTest {

    private static final ResourceLocation A = ResourceLocation.parse("dungeontrain:dungeon_train/carts_100");

    private static PlayerProgressSnapshot.Advancements profile(boolean tainted, ResourceLocation... granted) {
        return new PlayerProgressSnapshot.Advancements(Set.of(granted), Set.of(), Map.of(), tainted);
    }

    @Test
    @DisplayName("a player is asked about once they have been alive in the world for 30 seconds")
    void settledAfterThirtySeconds() {
        assertFalse(ProgressFollow.settled(0, true));
        assertFalse(ProgressFollow.settled(ProgressFollow.SETTLE_TICKS - 1, true));
        assertTrue(ProgressFollow.settled(ProgressFollow.SETTLE_TICKS, true));
        assertFalse(ProgressFollow.settled(ProgressFollow.SETTLE_TICKS * 2, false));
    }

    @Test
    @DisplayName("edited and empty profiles are left out, and the list given is not changed")
    void usableDropsEditedProfiles() {
        Map<String, PlayerProgressSnapshot.Advancements> list = new LinkedHashMap<>();
        list.put("normal", profile(false, A));
        list.put("hard", profile(true, A));
        list.put("easy", profile(false));
        Map<String, PlayerProgressSnapshot.Advancements> usable = ProgressFollow.usable(list);
        assertEquals(Set.of("normal"), usable.keySet());
        assertEquals(3, list.size());
        assertTrue(ProgressFollow.usable(null).isEmpty());
    }
}
