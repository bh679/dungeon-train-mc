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
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The Engine Star: a carpet-thin window onto the night sky ({@link SkyboxSky#ENGINE_STAR}, as the cosmic
 * carpet is a window onto its sky) that a cosmic apple puts at the player's feet
 * ({@link games.brennan.dungeontrain.perks.EngineStarPlacement}), over which the client hangs the perk
 * constellation in 3D ({@code client/enginestar}). No item, no loot, cannot be broken: it goes when its
 * placement says so.
 *
 * <p>A {@link SkyboxBlock} so the skybox punch draws the window, with every solid trait the base class
 * gives taken back off: no outline (it can't be targeted, mined or picked), no collision (you stand in
 * it), no occlusion (the camera can be over it, and an occluding cell culls the neighbours it should show).</p>
 */
public class EngineStarBlock extends SkyboxBlock implements EntityBlock {

    public static final MapCodec<EngineStarBlock> CODEC = simpleCodec(EngineStarBlock::new);

    public EngineStarBlock(Properties properties) {
        super(SkyboxSky.ENGINE_STAR, properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return Shapes.empty();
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
