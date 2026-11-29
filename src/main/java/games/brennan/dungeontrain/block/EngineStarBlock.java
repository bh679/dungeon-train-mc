package games.brennan.dungeontrain.block;

import com.mojang.serialization.MapCodec;
import games.brennan.dungeontrain.block.entity.EngineStarBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The Engine Star: a thin plate a cosmic apple puts at the player's feet
 * ({@link games.brennan.dungeontrain.perks.EngineStarPlacement}), over which the client hangs the perk
 * constellation in 3D ({@code client/enginestar}). No item, no loot, no collision, cannot be broken: it
 * goes when its placement says so.
 */
public class EngineStarBlock extends Block implements EntityBlock {

    public static final MapCodec<EngineStarBlock> CODEC = simpleCodec(EngineStarBlock::new);

    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 1, 16);

    public EngineStarBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EngineStarBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != games.brennan.dungeontrain.registry.ModBlockEntities.ENGINE_STAR.get()) return null;
        return (l, pos, st, be) -> EngineStarBlockEntity.serverTick(l, pos, st, (EngineStarBlockEntity) be);
    }
}
