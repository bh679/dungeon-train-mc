package games.brennan.dungeontrain.block.stage;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.betterx.bclib.furniture.block.BaseChair;

/**
 * The Stage Chair: a placeholder for BetterNether / BetterEnd's {@code <wood>_chair}. Like that chair it is
 * two blocks tall, a seat ({@code top=false}) with its back above it ({@code top=true}): placing one puts
 * both halves down, and either half goes when the other does. Each half carries {@code facing} and
 * BCLib's own {@link BaseChair#TOP}, so the stamp turns it into a whole chair facing the same way.
 */
public class StageChairBlock extends StageSeatBlock {

    public static final MapCodec<StageChairBlock> CHAIR_CODEC = simpleCodec(StageChairBlock::new);

    private static final VoxelShape SHAPE_BOTTOM = Block.box(3, 0, 3, 13, 10, 13);
    private static final VoxelShape SHAPE_TOP = Block.box(3, 0, 3, 13, 8, 13);

    public StageChairBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(BaseChair.TOP, false));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CHAIR_CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(BaseChair.TOP);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockPos above = ctx.getClickedPos().above();
        if (above.getY() >= ctx.getLevel().getMaxBuildHeight()
            || !ctx.getLevel().getBlockState(above).canBeReplaced(ctx)) {
            return null;
        }
        return super.getStateForPlacement(ctx);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        level.setBlock(pos.above(), state.setValue(BaseChair.TOP, true), Block.UPDATE_ALL);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction dir, BlockState neighbour, LevelAccessor level,
                                     BlockPos pos, BlockPos neighbourPos) {
        boolean top = state.getValue(BaseChair.TOP);
        Direction partner = top ? Direction.DOWN : Direction.UP;
        if (dir == partner && !(neighbour.is(this) && neighbour.getValue(BaseChair.TOP) != top)) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, dir, neighbour, level, pos, neighbourPos);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return state.getValue(BaseChair.TOP) ? SHAPE_TOP : SHAPE_BOTTOM;
    }
}
