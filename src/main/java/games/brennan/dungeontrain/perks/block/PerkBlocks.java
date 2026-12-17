package games.brennan.dungeontrain.perks.block;

import games.brennan.dungeontrain.perks.PerksMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.registries.DeferredBlock;

/**
 * The two blocks cosmic apples place, found by id: the host registers them, because it draws them
 * with its own sky block renderer.
 */
public final class PerkBlocks {

    public static final DeferredBlock<Block> CONSTELLATION_WINDOW = block("constellation_window");
    public static final DeferredBlock<Block> ENGINE_STAR = block("engine_star");

    /** The Engine Star's floor is this thick, in blocks. */
    public static final double STAR_HEIGHT = 1.0 / 16.0;

    private PerkBlocks() {}

    private static DeferredBlock<Block> block(String path) {
        return DeferredBlock.createBlock(ResourceLocation.fromNamespaceAndPath(PerksMod.NAMESPACE, path));
    }
}
