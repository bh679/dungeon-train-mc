package games.brennan.dungeontrain.block.dungeonchest;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * The Dungeon Chest's Swap button, as a pure function over copies of the stacks involved: the chest's
 * {@link DungeonChestSlots#SIZE} slots, the four worn armour slots (helmet first, like the chest's), and
 * the player's 36 main slots (hotbar 0..8 first). It returns a fresh {@link Result}; the inputs are
 * never changed, and nothing is made or lost: every stack ends up in exactly one place.
 */
public final class DungeonChestMoves {

    /** Hotbar slots, the first of the main inventory. */
    public static final int HOTBAR = 9;

    /** Where everything is after a Swap. */
    public record Result(List<ItemStack> chest, List<ItemStack> worn, List<ItemStack> main) {}

    private DungeonChestMoves() {}

    /**
     * Swap: worn armour trades places with the chest's, and each weapon and tool slot trades with the
     * first hotbar item that fits it (or an empty hotbar slot, when the chest holds something and no
     * hotbar item fits). The key slots are left alone.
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
        for (int i = DungeonChestSlots.ARMOUR_COUNT; i < DungeonChestSlots.FIRST_KEY_SLOT; i++) {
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
    static ItemStack insert(List<ItemStack> main, ItemStack stack) {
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
