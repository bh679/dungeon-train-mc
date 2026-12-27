package games.brennan.dungeontrain.perks;

import games.brennan.dungeonperks.perks.host.PerksHost;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.Difficulty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Dungeon Train names one perk profile per difficulty; Dungeon Perks takes restored perks only into those (and the
 * test profile, and their Free Play partitions). The profile rules are tested in Dungeon Perks.
 */
class PerkProfilesTest {

    @Test
    @DisplayName("each difficulty has its own profile")
    void restorableProfiles() {
        List<String> profiles = Arrays.stream(Difficulty.values()).map(PerksHost.get()::profileFor).toList();
        assertEquals(List.of("peaceful", "easy", "normal", "hard"), profiles);
    }
}
