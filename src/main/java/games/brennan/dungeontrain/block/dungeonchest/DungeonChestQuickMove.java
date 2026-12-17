package games.brennan.dungeontrain.block.dungeonchest;

import java.util.List;

/**
 * Where a shift-click in the Dungeon Chest's screen sends a stack, as ranges of menu slots. The same routes
 * as an ordinary chest with Edible Backpacks' panels: the backpack is extra room behind the inventory.
 *
 * <p>The menu's slots are the chest's, the player's, the emerald slot, then the backpack's. Edible Backpacks'
 * own {@code ContainerQuickMove} takes everything between a container and the panels for the player's, which
 * here would include the emerald slot, so the menu routes its own.</p>
 */
final class DungeonChestQuickMove {

    static final int PLAYER_START = DungeonChestSlots.SIZE;
    static final int PLAYER_END = PLAYER_START + 36;
    /** The emerald slot comes after the player's, so the other slots keep their numbers. */
    static final int EMERALD = PLAYER_END;
    static final int BACKPACK_START = EMERALD + 1;

    /** Menu slots {@code start} up to, not including, {@code end}; {@code reverse} fills from the end. */
    record Range(int start, int end, boolean reverse) {}

    private DungeonChestQuickMove() {}

    /** Whether a stack in slot {@code index} is tried in the chest (or emeralds in the bank) first. */
    static boolean depositsFirst(int index) {
        return index >= PLAYER_START && index != EMERALD;
    }

    /** The ranges a stack from slot {@code index} fills, in order, after the chest where that is tried first. */
    static List<Range> ranges(int index, int slotCount) {
        Range player = new Range(PLAYER_START, PLAYER_END, !isBackpack(index));
        Range backpack = new Range(BACKPACK_START, slotCount, false);
        if (isBackpack(index)) return List.of(player);
        if (depositsFirst(index)) return List.of(backpack);
        return List.of(player, backpack);
    }

    private static boolean isBackpack(int index) {
        return index >= BACKPACK_START;
    }
}
