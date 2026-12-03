package games.brennan.dungeontrain.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Tells which fluid post-process marks can be dropped when a freshly generated chunk starts ticking.
 *
 * <p>{@code LevelChunk.postProcessGeneration} ticks every fluid position worldgen marked, back to
 * back on the server thread. Vanilla's noise aquifer marks 2,000 to 3,000 positions in an ocean or
 * lake chunk, and DT's fluid vetoes make each tick cost 5 to 18 µs, so a band of chunks promoted
 * ahead of the train froze the server (most common freeze in player lag reports, Dec 2026). About
 * 99.5% of those positions are sources walled in by sources and solid blocks, whose tick provably
 * does nothing:</p>
 * <ul>
 *   <li>{@code FlowingFluid.tick} skips its flowing branch for a source and calls {@code spread}.</li>
 *   <li>Down: {@code canSpreadTo} is false. A same-type source below refuses
 *       {@code canBeReplacedWith} (water and lava both), and a solid non-container block fails
 *       {@code canHoldFluid}.</li>
 *   <li>So {@code spreadToSides} runs, and {@code getSpread} adds no direction: {@code canPassThrough}
 *       is false for a same-type source and for a block that fails {@code canHoldFluid}. With an
 *       empty map nothing is set.</li>
 *   <li>Every DT {@code FlowingFluid*Mixin} and Sable's sub-level hook only veto (return false), so
 *       none can add a spread. Sable's sets false only when the block below is air, which is never
 *       inert here.</li>
 * </ul>
 * <p>Only vanilla water and lava qualify: a modded fluid may override {@code tick} or {@code spread},
 * so its marks always tick. A skipped tick also skips the {@code getNewLiquid} calls on the
 * neighbours, and with them NeoForge's {@code canCreateFluidSource} query; its answer cannot change
 * the outcome here, because every neighbour is already a source or a wall.</p>
 * <p>Measured A/B on the same run: 0 of ~500,000 inert ticks spread, and the mean post-process cost
 * fell from 10.6 to 1.7 ms per chunk. The test reads five neighbours, all inside the radius-1 ring
 * that {@code prepareTickingChunk} has already brought to FULL, so it never loads a chunk.</p>
 */
public final class InertFluidSource {

    /** Dev A/B switch ({@code /dungeontrain debug postprocess-fluid}). Off = vanilla ticks every mark. */
    public static volatile boolean enabled = true;

    public static final AtomicLong SKIPPED = new AtomicLong();
    public static final AtomicLong TICKED = new AtomicLong();

    private static final Direction[] CHECKED = {
        Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
    };

    private InertFluidSource() {}

    /** True when ticking {@code fluid} at {@code pos} cannot change any block. */
    public static boolean isInert(BlockGetter level, BlockPos pos, FluidState fluid) {
        if (!fluid.isSource() || !isVanillaWaterOrLava(fluid.getType())) {
            return false;
        }
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (Direction direction : CHECKED) {
            cursor.setWithOffset(pos, direction);
            if (!walls(level.getBlockState(cursor), fluid)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isVanillaWaterOrLava(Fluid type) {
        return type == Fluids.WATER || type == Fluids.LAVA;
    }

    /** A neighbour the source can neither flow into nor be changed by. */
    private static boolean walls(BlockState neighbour, FluidState fluid) {
        FluidState neighbourFluid = neighbour.getFluidState();
        if (neighbourFluid.isSource() && neighbourFluid.getType().isSame(fluid.getType())) {
            return true;
        }
        return !(neighbour.getBlock() instanceof LiquidBlockContainer) && neighbour.blocksMotion();
    }
}
