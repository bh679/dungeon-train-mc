package games.brennan.dungeontrain.block.dungeonchest;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.List;
import java.util.stream.IntStream;

/**
 * One Tribute-tab advancement per Dungeon Chest set bought ({@code dungeon_train/dungeon_chest_set_<n>}, sets 2
 * to {@link DungeonChestSets#MAX}), earned by the {@code gameplay_action} {@link #actionId}. Granted when a set is
 * bought, and again for every owned set each time the chest opens, so sets bought before the advancements
 * existed catch up. Vanilla dedupes the repeats.
 */
public final class DungeonChestAdvancements {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Prefix of the action ids: {@code dungeon_chest_set_<n>}, n counted from 1. */
    public static final String ACTION_PREFIX = "dungeon_chest_set_";

    private DungeonChestAdvancements() {}

    /** The action id of set {@code set}, counted from 1. */
    public static String actionId(int set) {
        return ACTION_PREFIX + set;
    }

    /** The action ids a player owning {@code ownedSets} sets has earned: one per set past the first. */
    public static List<String> earned(int ownedSets) {
        int owned = Math.min(ownedSets, DungeonChestSets.MAX);
        return IntStream.rangeClosed(2, owned).mapToObj(DungeonChestAdvancements::actionId).toList();
    }

    /** Fire the advancement of every set past the first that {@code ownedSets} covers. No-throw. */
    public static void grant(ServerPlayer player, int ownedSets) {
        try {
            for (String action : earned(ownedSets)) {
                ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, action);
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Dungeon Chest: set advancement grant failed: {}", e.toString());
        }
    }
}
