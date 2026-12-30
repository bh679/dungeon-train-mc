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
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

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

    /** Saplings would grow through the roof, mushrooms would spread and a wither rose hurts, so those stand in a pot. */
    static BlockState standing(Block flower) {
        boolean needsPot = flower instanceof SaplingBlock || flower instanceof MushroomBlock || flower == Blocks.WITHER_ROSE;
        return needsPot ? potted(flower) : flower.defaultBlockState();
    }

    /** {@code flower} in a pot; a potted poppy when it has none. */
    static BlockState potted(Block flower) {
        return ((FlowerPotBlock) Blocks.FLOWER_POT).getFullPotsView()
            .getOrDefault(BuiltInRegistries.BLOCK.getKey(flower), () -> Blocks.POTTED_POPPY).get().defaultBlockState();
    }

    /** Fill {@code box} with {@code flowers}, a stack per kind. Kinds there is no slot for go in as poppies, so none is lost. */
    static void store(Container box, List<Block> flowers) {
        List<ItemStack> stacks = stacks(flowers, box.getContainerSize());
        for (int slot = 0; slot < stacks.size(); slot++) box.setItem(slot, stacks.get(slot));
    }

    /** At most {@code slots} stacks: most planted kinds first, then poppies for the kinds that do not fit. */
    static List<ItemStack> stacks(List<Block> flowers, int slots) {
        Map<Block, Integer> counts = new LinkedHashMap<>();
        for (Block flower : flowers) counts.merge(flower, 1, Integer::sum);
        List<ItemStack> all = counts.entrySet().stream()
            .sorted(Map.Entry.<Block, Integer>comparingByValue().reversed())
            .flatMap(e -> split(e.getKey(), e.getValue()).stream()).toList();
        if (all.size() <= slots) return all;
        int keep = slots - 1;
        while (keep > 0 && keep + split(UNKNOWN, countFrom(all, keep)).size() > slots) keep--;
        return Stream.concat(all.subList(0, keep).stream(), split(UNKNOWN, countFrom(all, keep)).stream()).toList();
    }

    private static int countFrom(List<ItemStack> stacks, int first) {
        return stacks.subList(first, stacks.size()).stream().mapToInt(ItemStack::getCount).sum();
    }

    private static List<ItemStack> split(Block flower, int count) {
        Block item = new ItemStack(flower).isEmpty() ? UNKNOWN : flower;
        int max = item.asItem().getDefaultMaxStackSize();
        List<ItemStack> out = new java.util.ArrayList<>();
        for (int left = count; left > 0; left -= max) out.add(new ItemStack(item, Math.min(left, max)));
        return out;
    }
}
