package games.brennan.dungeontrain.worldgen;

import games.brennan.dungeontrain.portal.PortalTwinSpace;
import games.brennan.dungeontrain.ship.PlotWorldPositions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/**
 * Dries wet sponges inside the Nether transition band's core, as vanilla does in an {@code ultraWarm}
 * dimension. The band is still the <b>overworld</b>, so vanilla's own check never passes there.
 *
 * <p>A carriage block sits at its Sable plot coordinates, far from the band, so it is judged by where
 * the carriage holds it now ({@link PlotWorldPositions}). The Deeper Dark is not ultrawarm, and a
 * dimensional carriage's room is somewhere else entirely: sponges stay wet in both.</p>
 */
public final class NetherSpongeDrying {

    /** Level event id for vanilla's sponge-drying smoke puff. */
    private static final int DRYING_SMOKE_EVENT = 2009;

    private NetherSpongeDrying() {}

    /** Turn the wet sponge at {@code pos} into a dry one if it is in the Nether core; otherwise do nothing. */
    public static void dryIfInNether(ServerLevel level, BlockPos pos) {
        if (!isDryingAt(level, pos)) return;
        level.setBlock(pos, Blocks.SPONGE.defaultBlockState(), 3);
        level.levelEvent(DRYING_SMOKE_EVENT, pos, 0);
        level.playSound(null, pos, SoundEvents.WET_SPONGE_DRIES, SoundSource.BLOCKS, 1.0F,
                (1.0F + level.getRandom().nextFloat() * 0.2F) * 0.7F);
    }

    private static boolean isDryingAt(ServerLevel level, BlockPos pos) {
        if (!level.dimension().equals(Level.OVERWORLD)) return false;
        BlockPos world = PlotWorldPositions.worldBlock(level, pos);
        return NetherBand.isInNetherBiome(level, world.getX(), world.getZ())
                && !NetherBand.isOthersideAt(level, world.getX(), world.getZ())
                && !PortalTwinSpace.isInside(level, world.getX(), world.getY());
    }
}
