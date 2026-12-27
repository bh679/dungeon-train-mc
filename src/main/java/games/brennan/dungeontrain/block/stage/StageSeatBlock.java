package games.brennan.dungeontrain.block.stage;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The Stage Taburet and Stage Bar Stool: placeholders for BetterNether / BetterEnd's one-block seats
 * ({@code <wood>_taburet}, {@code <wood>_bar_stool}). They carry the seats' own {@code facing} property, so the
 * stamp keeps the way the builder turned them.
 */
public class StageSeatBlock extends HorizontalDirectionalBlock {

    public static final MapCodec<StageSeatBlock> CODEC = simpleCodec(StageSeatBlock::new);

    private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 16, 14);

    public StageSeatBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPE;
    }
}
