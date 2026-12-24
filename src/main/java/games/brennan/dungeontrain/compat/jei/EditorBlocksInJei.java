package games.brennan.dungeontrain.compat.jei;

import games.brennan.dungeontrain.block.flag.FlagPlaceholders;
import games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks;
import games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks;
import games.brennan.dungeontrain.registry.ModBlocks;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredItem;

import java.util.ArrayList;
import java.util.List;

/**
 * The template-authoring blocks DT keeps out of JEI: the stage and Track Stage placeholders, the flags, the
 * skyboxes and constellation blocks, the Variant Placeholder, Forced Air and the Drifting Engine Block. They stay in
 * the creative tabs for the editor; JEI copies those tabs, so {@link DungeonTrainJeiPlugin} removes them again.
 * No JEI types here, so this class loads without JEI.
 */
public final class EditorBlocksInJei {

    private EditorBlocksInJei() {}

    /** One stack of each hidden item. */
    public static List<ItemStack> stacks() {
        List<ItemStack> out = new ArrayList<>();
        addAll(out, StagePlaceholderBlocks.items());
        addAll(out, TrackStagePlaceholderBlocks.items());
        addAll(out, FlagPlaceholders.items());
        addAll(out, List.of(games.brennan.dungeontrain.registry.ModItems.STAGE_CUSHION_PRIMARY,
            games.brennan.dungeontrain.registry.ModItems.STAGE_CUSHION_SECONDARY));
        addAll(out, List.of(
            ModBlocks.SKYBOX_BLOCK_ITEM, ModBlocks.SKYBOX_SURFACE_ITEM, ModBlocks.SKYBOX_END_ITEM,
            ModBlocks.SKYBOX_NETHER_ITEM, ModBlocks.SKYBOX_UPSIDE_DOWN_ITEM, ModBlocks.SKYBOX_NIGHT_ITEM,
            ModBlocks.SKYBOX_SUNRISE_ITEM, ModBlocks.CONSTELLATION_WINDOW_ITEM, ModBlocks.CONSTELLATION_HAZE_ITEM,
            ModBlocks.VARIANT_PLACEHOLDER_ITEM, ModBlocks.FORCED_AIR_ITEM, ModBlocks.ENGINE_BLOCK_ITEM));
        return List.copyOf(out);
    }

    private static void addAll(List<ItemStack> out, List<? extends DeferredItem<?>> items) {
        for (DeferredItem<?> item : items) out.add(new ItemStack(item.get()));
    }
}
