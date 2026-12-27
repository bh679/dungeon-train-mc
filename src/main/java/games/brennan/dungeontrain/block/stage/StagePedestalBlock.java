package games.brennan.dungeontrain.block.stage;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Containers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The Stage Pedestal: a stage placeholder that becomes the stage's BetterEnd pedestal at generation
 * ({@code StagePalette#pedestal}). It has its own one-item block entity so the editor's loot menu can link
 * a container pool to it like a real pedestal; the stamp carries that tag onto the real pedestal.
 */
public class StagePedestalBlock extends BaseEntityBlock {

    public static final MapCodec<StagePedestalBlock> CODEC = simpleCodec(StagePedestalBlock::new);

    public StagePedestalBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new StagePedestalBlockEntity(pos, state);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof StagePedestalBlockEntity be) {
            Containers.dropContents(level, pos, be);
        }
        super.onRemove(state, level, pos, newState, moved);
    }
}
