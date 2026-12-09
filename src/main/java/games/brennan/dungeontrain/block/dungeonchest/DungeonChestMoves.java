package games.brennan.dungeontrain.block.dungeonchest;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * The Dungeon Chest's three buttons, as pure functions over copies of the stacks involved: the chest's
 * {@link DungeonChestSlots#SIZE} slots, the four worn armour slots (helmet first, like the chest's), and
 * the player's 36 main slots (hotbar 0..8 first). Each returns a fresh {@link Result}; the inputs are
 * never changed, and nothing is made or lost: every stack ends up in exactly one place.
 */
public final class DungeonChestMoves {

    /** Hotbar slots, the first of the main inventory. */
    public static final int HOTBAR = 9;

    /** Where everything is after a button press. */
    public record Result(List<ItemStack> chest, List<ItemStack> worn, List<ItemStack> main) {}

    private DungeonChestMoves() {}

    /**
     * Take all: armour goes on where the player wears nothing in that slot, everything else into the
     * inventory (stacking first, then empty slots). What doesn't fit stays in the chest.
     */
    public static Result takeAll(List<ItemStack> chest, List<ItemStack> worn, List<ItemStack> main) {
        List<ItemStack> c = copy(chest), w = copy(worn), m = copy(main);
        for (int i = 0; i < c.size(); i++) {
            ItemStack stack = c.get(i);
            if (stack.isEmpty()) continue;
            if (i < DungeonChestSlots.ARMOUR_COUNT && w.get(i).isEmpty()) {
                w.set(i, stack);
                c.set(i, ItemStack.EMPTY);
                continue;
            }
            c.set(i, insert(m, stack));
        }
        return new Result(c, w, m);
    }

    /**
     * Store all: worn armour into the chest's empty armour slots, then the first matching weapons, tools
     * and keys from the inventory (hotbar first) into the chest's empty slots. Keys also top up a key
     * stack already in the chest.
     */
    public static Result storeAll(List<ItemStack> chest, List<ItemStack> worn, List<ItemStack> main) {
        List<ItemStack> c = copy(chest), w = copy(worn), m = copy(main);
        for (int i = 0; i < DungeonChestSlots.ARMOUR_COUNT; i++) {
            if (c.get(i).isEmpty() && !w.get(i).isEmpty() && !boundOn(w.get(i)) && DungeonChestSlots.accepts(i, w.get(i))) {
                c.set(i, w.get(i));
                w.set(i, ItemStack.EMPTY);
            }
        }
        for (int i = DungeonChestSlots.ARMOUR_COUNT; i < c.size(); i++) {
            for (int j = 0; j < m.size(); j++) {
                ItemStack held = m.get(j);
                if (held.isEmpty() || !DungeonChestSlots.accepts(i, held)) continue;
                ItemStack in = c.get(i);
                if (in.isEmpty()) {
                    c.set(i, held);
                    m.set(j, ItemStack.EMPTY);
                    if (i != DungeonChestSlots.KEY_SLOT) break;
                } else if (i == DungeonChestSlots.KEY_SLOT && ItemStack.isSameItemSameComponents(in, held)) {
                    int room = in.getMaxStackSize() - in.getCount();
                    if (room <= 0) break;
                    int moved = Math.min(room, held.getCount());
                    c.set(i, in.copyWithCount(in.getCount() + moved));
                    m.set(j, held.getCount() == moved ? ItemStack.EMPTY : held.copyWithCount(held.getCount() - moved));
                } else if (!in.isEmpty() && i != DungeonChestSlots.KEY_SLOT) {
                    break;
                }
            }
        }
        return new Result(c, w, m);
    }

    /**
     * Swap: worn armour trades places with the chest's, and each weapon and tool slot trades with the
     * first hotbar item that fits it (or an empty hotbar slot, when the chest holds something and no
     * hotbar item fits). The key slot is left alone.
     */
    public static Result swap(List<ItemStack> chest, List<ItemStack> worn, List<ItemStack> main) {
        List<ItemStack> c = copy(chest), w = copy(worn), m = copy(main);
        for (int i = 0; i < DungeonChestSlots.ARMOUR_COUNT; i++) {
            ItemStack wearing = w.get(i);
            if (boundOn(wearing) || !DungeonChestSlots.accepts(i, wearing)) continue;
            w.set(i, c.get(i));
            c.set(i, wearing);
        }
        boolean[] used = new boolean[HOTBAR];
        for (int i = DungeonChestSlots.ARMOUR_COUNT; i < DungeonChestSlots.KEY_SLOT; i++) {
            int j = firstHotbarFit(m, i, used);
            if (j < 0 && !c.get(i).isEmpty()) j = firstEmptyHotbar(m, used);
            if (j < 0) continue;
            used[j] = true;
            ItemStack held = m.get(j);
            m.set(j, c.get(i));
            c.set(i, held);
        }
        return new Result(c, w, m);
    }

    /** Curse of Binding: worn armour that can't come off, so no button takes it off either. */
    static boolean boundOn(ItemStack worn) {
        return !worn.isEmpty() && EnchantmentHelper.has(worn, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE);
    }

    private static int firstHotbarFit(List<ItemStack> main, int chestSlot, boolean[] used) {
        for (int j = 0; j < Math.min(HOTBAR, main.size()); j++) {
            ItemStack held = main.get(j);
            if (!used[j] && !held.isEmpty() && DungeonChestSlots.accepts(chestSlot, held)) return j;
        }
        return -1;
    }

    private static int firstEmptyHotbar(List<ItemStack> main, boolean[] used) {
        for (int j = 0; j < Math.min(HOTBAR, main.size()); j++) {
            if (!used[j] && main.get(j).isEmpty()) return j;
        }
        return -1;
    }

    /** Puts {@code stack} into {@code main}, stacking first; returns what didn't fit. */
    private static ItemStack insert(List<ItemStack> main, ItemStack stack) {
        int left = stack.getCount();
        for (int j = 0; j < main.size() && left > 0; j++) {
            ItemStack in = main.get(j);
            if (in.isEmpty() || !ItemStack.isSameItemSameComponents(in, stack)) continue;
            int room = in.getMaxStackSize() - in.getCount();
            if (room <= 0) continue;
            int moved = Math.min(room, left);
            main.set(j, in.copyWithCount(in.getCount() + moved));
            left -= moved;
        }
        for (int j = 0; j < main.size() && left > 0; j++) {
            if (!main.get(j).isEmpty()) continue;
            int moved = Math.min(stack.getMaxStackSize(), left);
            main.set(j, stack.copyWithCount(moved));
            left -= moved;
        }
        return left <= 0 ? ItemStack.EMPTY : stack.copyWithCount(left);
    }

    private static List<ItemStack> copy(List<ItemStack> stacks) {
        List<ItemStack> out = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) out.add(stack.copy());
        return out;
    }
}
