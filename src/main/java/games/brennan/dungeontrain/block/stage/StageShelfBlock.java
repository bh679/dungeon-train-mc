package games.brennan.dungeontrain.block.stage;

import com.blackgear.vanillabackport.common.level.blocks.ShelfBlock;
import com.blackgear.vanillabackport.common.level.blocks.SideChainPart;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The Stage Shelf: a placeholder for VanillaBackport's {@code minecraft:<wood>_shelf}. It carries the shelf's
 * own block-state properties ({@code facing}, {@code powered}, {@code side_chain}, {@code waterlogged}), so a
 * builder can set them with the debug stick and the stamp keeps them. No block entity: a placeholder holds no
 * items, and the real shelf makes its own when it is stamped.
 */
public class StageShelfBlock extends HorizontalDirectionalBlock {

    public static final MapCodec<StageShelfBlock> CODEC = simpleCodec(StageShelfBlock::new);

    private static final VoxelShape NORTH = Block.box(0, 0, 11, 16, 16, 16);
    private static final VoxelShape SOUTH = Block.box(0, 0, 0, 16, 16, 5);
    private static final VoxelShape WEST = Block.box(11, 0, 0, 16, 16, 16);
    private static final VoxelShape EAST = Block.box(0, 0, 0, 5, 16, 16);

    public StageShelfBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
            .setValue(FACING, Direction.NORTH)
            .setValue(ShelfBlock.POWERED, false)
            .setValue(ShelfBlock.SIDE_CHAIN_PART, SideChainPart.UNCONNECTED)
            .setValue(ShelfBlock.WATERLOGGED, false));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ShelfBlock.POWERED, ShelfBlock.SIDE_CHAIN_PART, ShelfBlock.WATERLOGGED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        boolean water = ctx.getLevel().getFluidState(ctx.getClickedPos()).getType() == Fluids.WATER;
        return defaultBlockState()
            .setValue(FACING, ctx.getHorizontalDirection().getOpposite())
            .setValue(ShelfBlock.WATERLOGGED, water);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(ShelfBlock.WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return switch (state.getValue(FACING)) {
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            case EAST -> EAST;
            case NORTH -> NORTH;
            default -> Shapes.block();
        };
    }
}
