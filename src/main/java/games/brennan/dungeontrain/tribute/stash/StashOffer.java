package games.brennan.dungeontrain.tribute.stash;

import games.brennan.dungeontrain.block.dungeonchest.DungeonChestEmeralds;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSlots;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * When the stash screen is worth showing, and which items it has room for. Pure rules over what the Dungeon
 * Chest holds and what lies outside it.
 */
public final class StashOffer {

    /** Height of a chest's name over its slots, the gap under them, and a slot. */
    public static final int LABEL_H = 11, GROUP_GAP = 4, SLOT = 18;

    /** The space the screen has for the items outside the chest: slots across, and pixels down. */
    public record Room(int columns, int height) {}

    private StashOffer() {}

    /**
     * Whether the run being left is the player's first ever, so items may still be moved on the stash screen.
     * {@code games} already counts this run if it ended in death.
     */
    static boolean isFirstEverRun(long games, boolean dead) {
        return games - (dead ? 1 : 0) <= 0;
    }

    /** Whether the Dungeon Chest has a kind of slot for {@code stack}. */
    static boolean isStashable(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (DungeonChestEmeralds.banks(stack)) return true;
        for (int i = 0; i < DungeonChestSlots.BASE; i++) {
            if (DungeonChestSlots.accepts(i, stack)) return true;
        }
        return false;
    }

    /** Whether {@code stack} is emeralds, or a key the chest holding {@code kept} still has room for. */
    static boolean isLooseChange(ItemStack stack, List<ItemStack> kept) {
        if (stack.isEmpty()) return false;
        if (DungeonChestEmeralds.banks(stack)) return true;
        for (int i = DungeonChestSlots.FIRST_KEY_SLOT; i < DungeonChestSlots.BASE; i++) {
            if (!DungeonChestSlots.accepts(i, stack)) continue;
            ItemStack there = kept.get(i);
            if (there.isEmpty()) return true;
            if (ItemStack.isSameItemSameComponents(there, stack) && there.getCount() < there.getMaxStackSize()) return true;
        }
        return false;
    }

    /**
     * Whether to ask: there are keys or emeralds outside the chest it has room for, or it is empty and
     * anything at all could go in it.
     */
    static boolean shouldAsk(List<ItemStack> kept, long emeralds, List<ItemStack> outside) {
        boolean empty = emeralds <= 0 && kept.stream().allMatch(ItemStack::isEmpty);
        return outside.stream().anyMatch(s -> isLooseChange(s, kept) || empty && isStashable(s));
    }

    /**
     * Where an item has to be for the screen to ask about it: on the player or in their Ender Chest. The
     * Tribute Chest and the chests standing in their tribute room are kept anyway, so they never ask.
     */
    static final Set<StashSources.Source> ASKS_FOR = Set.of(StashSources.Source.ON_YOU, StashSources.Source.ENDER_CHEST);

    /** {@link #shouldAsk(List, long, List)} over only the items in {@link #ASKS_FOR}; {@code sources} is one per item. */
    static boolean shouldAsk(List<ItemStack> kept, long emeralds, List<StashSources.Source> sources, List<ItemStack> outside) {
        List<ItemStack> asking = new ArrayList<>();
        for (int i = 0; i < outside.size(); i++) {
            if (ASKS_FOR.contains(sources.get(i))) asking.add(outside.get(i));
        }
        return shouldAsk(kept, emeralds, asking);
    }

    /**
     * Which of the items there is room to show, taking them in {@code order} (most wanted first).
     *
     * @param groups for each item, the chest it is in
     * @return the indices shown, smallest first
     */
    static List<Integer> fitting(List<Integer> groups, List<Integer> order, Room room) {
        int[] inGroup = new int[groups.stream().mapToInt(g -> g + 1).max().orElse(0)];
        List<Integer> out = new ArrayList<>();
        for (int item : order) {
            int group = groups.get(item);
            inGroup[group]++;
            if (height(inGroup, room.columns()) <= room.height()) out.add(item);
            else inGroup[group]--;
        }
        return out.stream().sorted().toList();
    }

    /** The height of groups holding {@code counts} items each, in rows of {@code columns}. */
    static int height(int[] counts, int columns) {
        int h = 0;
        for (int count : counts) {
            if (count > 0) h += LABEL_H + Math.ceilDiv(count, Math.max(1, columns)) * SLOT + GROUP_GAP;
        }
        return h;
    }
}
