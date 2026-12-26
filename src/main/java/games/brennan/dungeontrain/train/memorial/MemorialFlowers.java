package games.brennan.dungeontrain.train.memorial;

import games.brennan.dungeontrain.event.FlowerTributeEvents;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Honour;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The flowers of a book as blocks and items. The relay keeps only a flower's name, so it is matched back to the
 * {@code tribute_flowers} block of that name; one this game does not have stands as a poppy.
 */
final class MemorialFlowers {

    private static final Block UNKNOWN = Blocks.POPPY;

    private MemorialFlowers() {}

    /** One block per flower, in the book's order. */
    static List<Block> blocks(List<Honour> flowers) {
        Map<String, Block> byName = new HashMap<>();
        for (Holder<Block> holder : BuiltInRegistries.BLOCK.getTagOrEmpty(FlowerTributeEvents.TRIBUTE_FLOWERS)) {
            byName.put(holder.value().getDescriptionId(), holder.value());
        }
        return flowers.stream().map(h -> byName.getOrDefault(h.flowerKey() == null ? "" : h.flowerKey(), UNKNOWN)).toList();
    }

    /** Saplings would grow through the roof and a wither rose hurts, so those stand in a pot. */
    static BlockState standing(Block flower) {
        if (!(flower instanceof SaplingBlock) && flower != Blocks.WITHER_ROSE) return flower.defaultBlockState();
        return potted(flower);
    }

    /** {@code flower} in a pot; a potted poppy when it has none. */
    static BlockState potted(Block flower) {
        return ((FlowerPotBlock) Blocks.FLOWER_POT).getFullPotsView()
            .getOrDefault(BuiltInRegistries.BLOCK.getKey(flower), () -> Blocks.POTTED_POPPY).get().defaultBlockState();
    }

    /** Fill {@code box} with {@code flowers}, a stack per kind. Kinds past its last slot go in as poppies on top of it. */
    static void store(Container box, List<Block> flowers) {
        List<ItemStack> stacks = stacks(flowers, box.getContainerSize());
        for (int slot = 0; slot < stacks.size(); slot++) box.setItem(slot, stacks.get(slot));
    }

    /** At most {@code slots} stacks: most planted kinds first, the last slot taking poppies for kinds that do not fit. */
    static List<ItemStack> stacks(List<Block> flowers, int slots) {
        Map<Block, Integer> counts = new LinkedHashMap<>();
        for (Block flower : flowers) counts.merge(flower, 1, Integer::sum);
        List<ItemStack> all = counts.entrySet().stream()
            .sorted(Map.Entry.<Block, Integer>comparingByValue().reversed())
            .flatMap(e -> split(e.getKey(), e.getValue()).stream()).toList();
        if (all.size() <= slots) return all;
        int left = all.subList(slots - 1, all.size()).stream().mapToInt(ItemStack::getCount).sum();
        List<ItemStack> kept = new java.util.ArrayList<>(all.subList(0, slots - 1));
        kept.add(new ItemStack(UNKNOWN, Math.min(left, UNKNOWN.asItem().getDefaultMaxStackSize())));
        return List.copyOf(kept);
    }

    private static List<ItemStack> split(Block flower, int count) {
        Block item = new ItemStack(flower).isEmpty() ? UNKNOWN : flower;
        int max = item.asItem().getDefaultMaxStackSize();
        List<ItemStack> out = new java.util.ArrayList<>();
        for (int left = count; left > 0; left -= max) out.add(new ItemStack(item, Math.min(left, max)));
        return out;
    }
}
