package games.brennan.dungeontrain.nap;

import games.brennan.dungeontrain.builder.BuilderWorldLayout;
import games.brennan.dungeontrain.editor.EditorWorldLayout;
import games.brennan.dungeontrain.ship.sable.CarriagePlotResolver;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/**
 * Whether a bed or respawn anchor offers a nap: save the player, quit, and delete the world
 * ({@link NapService}).
 *
 * <p>Singleplayer only for now: the integrated server's owner, alone on it (no LAN guests), in a
 * real run world (one that starts with a train, not the Train Builder or Editor). The spot must be
 * part of the train ({@link #trainSubLevelAt}): a bed out in the world, in a village, or an anchor or
 * obelisk off the train sleeps the vanilla way and offers nothing. On the train any one works, the
 * train's own or one a player placed, as long as it works where it stands now
 * ({@link HostileBandBeds}): a bed that would explode, in a Nether or End core, never offers a nap,
 * and an anchor only offers one in the Nether. A carriage bed asleep as the train rolls into the
 * Nether loses its night prompt.</p>
 */
public final class NapEligibility {

    private NapEligibility() {}

    /** The run-level half of the rule: who is asking, and in what world. */
    public static boolean runAllowsNap(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null || server.isDedicatedServer()) return false;
        if (!server.isSingleplayerOwner(player.getGameProfile())) return false;
        if (server.getPlayerCount() != 1) return false;
        if (!player.isAlive() || player.isSpectator()) return false;
        ServerLevel level = player.serverLevel();
        if (EditorWorldLayout.isEditorWorld(level) || isBuilderWorld(level)) return false;
        return DungeonTrainWorldData.get(server.overworld()).startsWithTrain();
    }

    /**
     * Whether the bed, anchor or obelisk at {@code pos} offers a nap where it stands: on the train,
     * and not one that would explode here (an exploding bed, an anchor outside the Nether).
     */
    public static boolean spotWorks(ServerLevel level, BlockPos pos) {
        if (trainSubLevelAt(level, pos) == null) return false;
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof BedBlock) return !HostileBandBeds.bedExplodes(level, pos);
        if (state.getBlock() instanceof RespawnAnchorBlock) return HostileBandBeds.anchorWorks(level, pos);
        if (RespawnObelisks.isObelisk(state)) return HostileBandBeds.obeliskWorks(level, pos);
        return false;
    }

    /** Both halves: a bed, anchor or obelisk on the train that works here, in a run that allows a nap. */
    public static boolean canNap(ServerPlayer player, BlockPos spot) {
        return runAllowsNap(player) && spotWorks(player.serverLevel(), spot);
    }

    /**
     * Vanilla's "monsters nearby" test for resting at {@code pos}: any monster within 8 blocks across
     * and 5 up or down that would keep the player awake. Creative players are never kept awake.
     *
     * <p>One change from vanilla: an enderman only counts while it is after this player. The End is full
     * of calm ones, and counting them would rule out every nap at an obelisk there.</p>
     */
    public static boolean monstersNearby(ServerPlayer player, BlockPos pos) {
        if (player.isCreative()) return false;
        Vec3 c = Vec3.atBottomCenterOf(pos);
        return !player.level().getEntitiesOfClass(Monster.class,
            new AABB(c.x - 8.0, c.y - 5.0, c.z - 8.0, c.x + 8.0, c.y + 5.0, c.z + 8.0),
            m -> m.isPreventingPlayerRest(player) && (!(m instanceof EnderMan e) || e.getTarget() == player)).isEmpty();
    }

    /** The Dungeon Train carriage group whose plot holds {@code pos}, or null when it is not on the train. */
    public static ServerSubLevel trainSubLevelAt(ServerLevel level, BlockPos pos) {
        try {
            ServerSubLevel sub = CarriagePlotResolver.subLevelAt(level, new ChunkPos(pos));
            return isTrainCarriage(sub != null, sub != null && SableManagedShip.isDungeonTrainManaged(sub)) ? sub : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The rule alone: in some sub-level's plot, and that sub-level is a DT carriage group. */
    static boolean isTrainCarriage(boolean inSubLevel, boolean dungeonTrainManaged) {
        return inSubLevel && dungeonTrainManaged;
    }

    /**
     * World X of the train bed at plot position {@code pos} as the carriage stands now, or
     * {@code fallback} when it is not on the train or the pose can't be read.
     */
    public static double trainWorldX(ServerLevel level, BlockPos pos, double fallback) {
        ServerSubLevel sub = trainSubLevelAt(level, pos);
        if (sub == null) return fallback;
        try {
            Vector3d w = sub.logicalPose().transformPosition(new Vector3d(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5));
            return Double.isFinite(w.x) ? w.x : fallback;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static boolean isBuilderWorld(ServerLevel level) {
        try {
            return level.dimensionTypeRegistration().is(BuilderWorldLayout.BUILDER_DIMENSION_TYPE);
        } catch (Throwable t) {
            return false;
        }
    }
}
