package games.brennan.dungeontrain.perks.block;

import games.brennan.dungeontrain.block.ConstellationWindowBlock;
import games.brennan.dungeontrain.perks.PerksGate;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * What the two constellation blocks ({@link ConstellationWindowBlock}, {@link ConstellationHazeBlock})
 * share: you can stand <em>in</em> one but never <em>on</em> one, and outside a perks-on world they
 * are not there at all.
 *
 * <p>Standing in one opens a patch of night sky holding the perks constellation, 15 to 45 degrees up (as high as the player looked) — see
 * {@code client.constellation.ConstellationCrack}. The block itself only answers "is this a
 * constellation block, and is it switched on".</p>
 */
public final class ConstellationBlocks {

    private ConstellationBlocks() {}

    /**
     * How far past each side of the cosmic carpet (the window block) a player still counts as in it,
     * on X and Z: half a block, so the area is a 2x2 square centred on the carpet. It keeps the sky
     * open (client) and keeps the carpet down (server). The haze block keeps its own 1x1.
     */
    public static final double CARPET_REACH = 0.5;

    /** Is {@code state} a switched-on cosmic carpet (the window block)? */
    public static boolean isLiveCarpet(BlockState state) {
        return state.getBlock() instanceof ConstellationWindowBlock && active();
    }

    /**
     * Are constellation blocks live in this world? Only where perks are on (today: perks test worlds).
     *
     * <p>Asked from shape and render code that does not know its side, so it ORs both answers: a
     * dedicated server only ever sets the server flag, a remote client only the client flag, and in
     * single player they agree.</p>
     */
    public static boolean active() {
        return PerksGate.isOn() || PerksGate.isOnClient();
    }

    /** Is {@code state} either constellation block, switched on? */
    public static boolean isLive(BlockState state) {
        Block block = state.getBlock();
        return (block instanceof ConstellationWindowBlock || block instanceof ConstellationHazeBlock) && active();
    }

    /**
     * The outline / raycast shape: a full cube for a creative player in a live world (so it can be
     * picked and broken), nothing otherwise. Survival players cannot obtain these blocks, and an
     * outline drawn round a hole in the sky would break the illusion.
     */
    public static VoxelShape outline(CollisionContext context) {
        return outline(context, Shapes.block());
    }

    /** {@link #outline(CollisionContext)} with the block's own {@code shape} in place of the full cube. */
    public static VoxelShape outline(CollisionContext context, VoxelShape shape) {
        boolean creative = context instanceof EntityCollisionContext entity
            && entity.getEntity() instanceof Player player && player.isCreative();
        return creative && active() ? shape : Shapes.empty();
    }

    /** The window's height in blocks: carpet-thin, a hole in the floor. */
    public static final double WINDOW_HEIGHT = 1.0 / 16.0;
}
