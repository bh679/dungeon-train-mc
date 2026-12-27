package games.brennan.dungeontrain.block.dungeonchest;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;

import java.util.Map;

/**
 * How much of its worth a piece of gear is let off when it is taken out of the Dungeon Chest early: the simpler
 * the material, the more. Only the price goes by this; the level the gear is free at doesn't
 * ({@link DungeonChestLevels}).
 */
final class DungeonChestDiscounts {

    /** Percent off by the first word of the item's id, which for gear is its material. */
    private static final Map<String, Integer> BY_MATERIAL = Map.of(
        "wooden", 80, "leather", 80,
        "stone", 70, "copper", 70, "turtle", 70,
        "golden", 65, "chainmail", 65,
        "iron", 60,
        "diamond", 50,
        "netherite", 40);

    private static final int BOW = 60;
    private static final int TRIDENT = 50;
    /** Maces, shields, heads and any material not listed. */
    private static final int OTHER = 40;

    private DungeonChestDiscounts() {}

    /** The percent off {@code stack}'s worth, 0 to 100. */
    static int percentOff(ItemStack stack) {
        Item item = stack.getItem();
        if (item instanceof BowItem || item instanceof CrossbowItem) return BOW;
        if (item instanceof TridentItem) return TRIDENT;
        String path = BuiltInRegistries.ITEM.getKey(item).getPath();
        return BY_MATERIAL.getOrDefault(path.split("_", 2)[0], OTHER);
    }
}
