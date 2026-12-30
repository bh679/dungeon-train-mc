package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.block.PlaceholderShapes;
import games.brennan.dungeontrain.config.PlaceholderCollision;
import games.brennan.dungeontrain.editor.EditorWaterBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The hook for the editor's Liquid blocks setting ({@link EditorWaterBlocks}, which decides where it
 * applies): a liquid that answers like a block when it is pointed at, walked into, built against or
 * broken. Everywhere else each method falls through to vanilla.
 *
 * <p>{@code canBeReplaced} and {@code onDestroyedByPlayer} are not declared by {@link LiquidBlock},
 * so they are added as overrides rather than injected into.</p>
 */
@Mixin(LiquidBlock.class)
public abstract class LiquidBlockEditorSolidMixin extends Block {

    private LiquidBlockEditorSolidMixin(BlockBehaviour.Properties properties) {
        super(properties);
    }

    /** A full outline, so the crosshair stops on it. */
    @Inject(method = "getShape", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$editorOutline(BlockState state, BlockGetter level, BlockPos pos,
                                            CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
        if (EditorWaterBlocks.isBlock(state, level, pos)) cir.setReturnValue(Shapes.block());
    }

    @Inject(method = "getCollisionShape", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$editorCollision(BlockState state, BlockGetter level, BlockPos pos,
                                              CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
        PlaceholderCollision mode = EditorWaterBlocks.modeAt(state, level, pos);
        if (mode != PlaceholderCollision.AIR) cir.setReturnValue(PlaceholderShapes.collision(mode, pos, context));
    }

    /** A block placed on it goes beside it, not into it. */
    @Override
    protected boolean canBeReplaced(BlockState state, BlockPlaceContext context) {
        return !EditorWaterBlocks.isBlock(state, context.getLevel(), context.getClickedPos())
            && super.canBeReplaced(state, context);
    }

    /**
     * Breaking it leaves air. Vanilla removes a block by writing back whatever fluid stands in it, on
     * the server without looking at {@code fluid}, so for a liquid that would be the liquid itself.
     */
    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player,
                                       boolean willHarvest, FluidState fluid) {
        if (!EditorWaterBlocks.isBlock(state, level, pos)) {
            return super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
        }
        return level.setBlock(pos, Blocks.AIR.defaultBlockState(), level.isClientSide() ? Block.UPDATE_ALL_IMMEDIATE : Block.UPDATE_ALL);
    }
}
