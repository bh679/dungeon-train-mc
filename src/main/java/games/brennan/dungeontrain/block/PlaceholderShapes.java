package games.brennan.dungeontrain.block;

import games.brennan.dungeontrain.config.PlaceholderCollision;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The collision shape behind each {@link PlaceholderCollision} mode, shared by the editor's
 * empty-cell marker ({@link VariantPlaceholderBlock}) and its solid liquids
 * ({@link games.brennan.dungeontrain.editor.EditorWaterBlocks}) so the two feel the same underfoot.
 *
 * <p>Half solid is solid only under an entity whose feet are on or above the top face and that
 * isn't sneaking to drop (the {@code ScaffoldingBlock} test), so walking in from the side, or
 * standing inside one, passes through. Once an entity is inside one it stays air for that entity
 * until it has stepped out sideways ({@link PlaceholderPassThrough}), so jumping inside a block
 * falls back into it rather than landing on top.</p>
 */
public final class PlaceholderShapes {

    private PlaceholderShapes() {}

    /** The collision shape of the block at {@code pos} for {@code context} under {@code mode}. */
    public static VoxelShape collision(PlaceholderCollision mode, BlockPos pos, CollisionContext context) {
        return switch (mode) {
            case SOLID -> Shapes.block();
            case AIR -> Shapes.empty();
            case HALF_SOLID -> isHalfSolidFloor(pos, context) ? Shapes.block() : Shapes.empty();
        };
    }

    /** Half solid: a floor to whoever is on top and not sneaking, unless they are passing through it. */
    private static boolean isHalfSolidFloor(BlockPos pos, CollisionContext context) {
        if (context instanceof EntityCollisionContext entityContext && entityContext.getEntity() != null
                && PlaceholderPassThrough.isPassingThrough(entityContext.getEntity(), pos)) {
            return false;
        }
        return context.isAbove(Shapes.block(), pos, true) && !context.isDescending();
    }
}
