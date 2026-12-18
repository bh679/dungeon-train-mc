package games.brennan.dungeontrain.block;

import games.brennan.dungeontrain.perks.block.ConstellationWindow;
import games.brennan.dungeontrain.perks.block.ConstellationBlocks;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Constellation block, look 1: from outside it is a skybox hole showing the constellation sky
 * ({@link SkyboxSky#CONSTELLATION}); step into it and the sky patch opens round you.
 *
 * <p>A {@link SkyboxBlock} so the existing depth punch and stencil draw its window, but with every
 * solid trait the base class insists on taken back off: no collision (you walk into it, never onto
 * it), only a carpet-thin outline (so it can be mined, like glass, for nothing), no occlusion (the
 * camera sits inside it, and an occluding cube round the camera culls the neighbours it should be
 * showing), and the author's skybox switch does not apply — this block is
 * gated on perks instead ({@link ConstellationBlocks#active()}).</p>
 */
public class ConstellationWindowBlock extends SkyboxBlock implements ConstellationWindow {

    public static final MapCodec<ConstellationWindowBlock> CODEC = simpleCodec(ConstellationWindowBlock::new);

    /** The outline: carpet-thin, {@link ConstellationBlocks#WINDOW_HEIGHT} tall. */
    private static final VoxelShape CARPET = Shapes.box(0, 0, 0, 1, ConstellationBlocks.WINDOW_HEIGHT, 1);

    public ConstellationWindowBlock(BlockBehaviour.Properties properties) {
        super(SkyboxSky.CONSTELLATION, properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        // A carpet's outline, for everyone, so it can be aimed at and mined like glass. Not there at all
        // outside a perks-on world.
        return ConstellationBlocks.active() ? CARPET : Shapes.empty();
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @Override
    protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return Shapes.empty();
    }
}
