package games.brennan.dungeontrain.trainperks.builder;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.DisabledModContent;
import games.brennan.dungeontrain.compat.TradeEverythingBridge;
import games.brennan.dungeontrain.worldgen.CycleLayout;
import games.brennan.dungeontrain.worldgen.WorldGenCycle;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Every block Bonus Blocks may hand out at a point along the track: the overworld list always, the Nether
 * and End lists once their first band is behind. The lists are block tags
 * ({@code data/dungeontrain/tags/block/bonus_blocks/}), full building blocks only.
 */
final class BonusBlocksPool {

    static final TagKey<Block> OVERWORLD = tag("overworld");
    static final TagKey<Block> NETHER = tag("nether");
    static final TagKey<Block> END = tag("end");

    private BonusBlocksPool() {}

    /** The blocks on offer to a player at {@code worldX}, in id order so a seeded pick is repeatable. */
    static List<Block> at(int worldX) {
        WorldGenCycle cycle = WorldGenCycle.fromConfig();
        List<Block> out = new ArrayList<>();
        addAll(out, OVERWORLD);
        if (hasPassed(cycle, CycleLayout.Type.NETHER, worldX)) addAll(out, NETHER);
        if (hasPassed(cycle, CycleLayout.Type.END, worldX)) addAll(out, END);
        out.sort(Comparator.comparing(b -> BuiltInRegistries.BLOCK.getKey(b).toString()));
        return List.copyOf(out);
    }

    /**
     * Whether {@code worldX} lies beyond a whole band of {@code type} on the train's side of the cycle
     * anchor. Inside the first one is not past it; back-to-back End slots count as one band. A classic
     * cycle (no layout) only counts from its second lap.
     */
    static boolean hasPassed(WorldGenCycle cycle, CycleLayout.Type type, int worldX) {
        if (worldX < cycle.startX()) return false;
        long lap = cycle.cycleIndex(worldX);
        CycleLayout layout = cycle.layout();
        if (layout == null) return lap >= 1;
        if (lap >= 1) return layout.typeCount(type) > 0;
        int slot = cycle.slotIndexAt(worldX);
        if (slot < 0) return false;
        long base = layout.start(slot) + cycle.slotLocal(worldX);
        if (layout.slot(slot).type() == type) {
            base = (type == CycleLayout.Type.END ? layout.endGroupStart(slot) : layout.start(slot)) - 1;
        }
        return layout.occurrencesStarted(type, base) >= 0;
    }

    private static void addAll(List<Block> out, TagKey<Block> tag) {
        for (Holder<Block> holder : BuiltInRegistries.BLOCK.getTagOrEmpty(tag)) {
            Block block = holder.value();
            if (isAllowed(block) && !out.contains(block)) out.add(block);
        }
    }

    private static boolean isAllowed(Block block) {
        Item item = block.asItem();
        return item != Items.AIR && !DisabledModContent.isDisabledItem(item)
            && TradeEverythingBridge.valueSixteenths(new ItemStack(item)) <= BonusBlocks.MAX_VALUE_SIXTEENTHS;
    }

    private static TagKey<Block> tag(String name) {
        return TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "bonus_blocks/" + name));
    }
}
