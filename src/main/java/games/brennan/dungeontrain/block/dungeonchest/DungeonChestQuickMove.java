package games.brennan.dungeontrain.block.dungeonchest;

import java.util.ArrayList;
import java.util.List;

/**
 * Where a shift-click in the Dungeon Chest's screen sends a stack, as ranges of menu slots. The same routes
 * as an ordinary chest with Edible Backpacks' panels: the backpack is extra room behind the inventory.
 *
 * <p>The menu's slots are the first set's and the keys', the player's, the emerald slot, the further sets',
 * then the backpack's. Edible Backpacks'
 * own {@code ContainerQuickMove} takes everything between a container and the panels for the player's, which
 * here would include the emerald slot, so the menu routes its own.</p>
 */
final class DungeonChestQuickMove {

    static final int PLAYER_START = DungeonChestSlots.BASE;
    static final int PLAYER_END = PLAYER_START + 36;
    /** The emerald slot comes after the player's, so the other slots keep their numbers. */
    static final int EMERALD = PLAYER_END;
    static final int MORE_SETS = EMERALD + 1;
    static final int BACKPACK_START = MORE_SETS + DungeonChestSlots.SIZE - DungeonChestSlots.BASE;

    /** Menu slots {@code start} up to, not including, {@code end}; {@code reverse} fills from the end. */
    record Range(int start, int end, boolean reverse) {}

    private DungeonChestQuickMove() {}

    /** The chest slot ({@link DungeonChestSlots}) at menu slot {@code index}, or -1 for any other slot. */
    static int chestSlot(int index) {
        if (index >= 0 && index < PLAYER_START) return index;
        return index >= MORE_SETS && index < BACKPACK_START ? index - MORE_SETS + DungeonChestSlots.BASE : -1;
    }

    /** The menu slot that shows chest slot {@code chestSlot}. */
    static int menuSlot(int chestSlot) {
        return chestSlot < DungeonChestSlots.BASE ? chestSlot : chestSlot - DungeonChestSlots.BASE + MORE_SETS;
    }

    /** The chest slots a shift-clicked stack tries, in order: the open set, the keys, the other owned sets. */
    static List<Integer> depositOrder(int page, int owned) {
        List<Integer> out = new ArrayList<>();
        if (page < owned) addSet(out, page);
        for (int i = DungeonChestSlots.FIRST_KEY_SLOT; i < DungeonChestSlots.BASE; i++) out.add(i);
        for (int set = 0; set < owned; set++) {
            if (set != page) addSet(out, set);
        }
        return List.copyOf(out);
    }

    private static void addSet(List<Integer> out, int set) {
        for (int column = 0; column < DungeonChestSlots.SET_SIZE; column++) out.add(DungeonChestSlots.index(set, column));
    }

    /** Whether a stack in slot {@code index} is tried in the chest (or emeralds in the bank) first. */
    static boolean depositsFirst(int index) {
        return index >= PLAYER_START && index != EMERALD && chestSlot(index) < 0;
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
