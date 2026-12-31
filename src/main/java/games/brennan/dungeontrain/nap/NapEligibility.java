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
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Whether a bed or respawn anchor offers a nap: save the player, quit, and delete the world
 * ({@link NapService}).
 *
 * <p>Not on a dedicated server. On a world shared over LAN the host and every guest can rest
 * ({@code party/PartySave} for the host, {@code party/GuestHandOver} for a guest), in a real run world (one that starts with a train, not the Train Builder or Editor). The spot must be
 * part of the train, a dimensional carriage included ({@link NapTrainSpot}): a bed out in the world, in a village, or an anchor or
 * obelisk off the train sleeps the vanilla way and offers nothing. On the train any one works, the
 * train's own or one a player placed, as long as it works where it stands now
 * ({@link HostileBandBeds}): a bed that would explode, in a Nether or End core, never offers a nap,
 * and an anchor only offers one in the Nether. A carriage bed asleep as the train rolls into the
 * Nether loses its night prompt.</p>
 */
public final class NapEligibility {

    /** How far across a mob keeps a player from resting, in blocks (vanilla beds: 8). */
    static final double REST_RANGE = 12.0;
    /** How far up or down it does, as vanilla. */
    static final double REST_HEIGHT = 5.0;

    private NapEligibility() {}

    /** The run-level half of the rule: who is asking, and in what world. */
    public static boolean runAllowsNap(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null || server.isDedicatedServer()) return false;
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
        if (!NapTrainSpot.at(level, pos).onTrain()) return false;
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof BedBlock) return !HostileBandBeds.bedExplodes(level, pos);
        if (state.getBlock() instanceof RespawnAnchorBlock) return HostileBandBeds.anchorWorks(level, pos);
        if (RespawnObelisks.isObelisk(state)) return HostileBandBeds.obeliskWorks(level, pos);
        return false;
    }

    /**
     * Whether {@code player} is on the train: standing on a carriage, or inside a dimensional carriage.
     * The AFK bed save's stand-in for {@link #spotWorks}, which judges a block.
     */
    public static boolean playerOnTrain(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        for (java.util.List<games.brennan.dungeontrain.train.Trains.Carriage> carriages
                : games.brennan.dungeontrain.train.Trains.byTrainId(level).values()) {
            if (!carriages.isEmpty()
                    && games.brennan.dungeontrain.ship.CarriageDeck.isOnTrainFootprint(carriages, player)) {
                return true;
            }
        }
        return NapTrainSpot.at(level, player.blockPosition()).onTrain();
    }

    /** Both halves: a bed, anchor or obelisk on the train that works here, in a run that allows a nap. */
    public static boolean canNap(ServerPlayer player, BlockPos spot) {
        return runAllowsNap(player) && spotWorks(player.serverLevel(), spot);
    }

    /**
     * Whether nearby mobs stop {@code player} resting at {@code pos}: a respawn anchor or obelisk is
     * blocked by any hostile ({@link #hostilesNearby}), a bed by vanilla's monsters ({@link #monstersNearby}).
     */
    public static boolean restBlocked(ServerPlayer player, BlockPos pos) {
        return isAnchorOrObelisk(player.level().getBlockState(pos))
            ? hostilesNearby(player, pos) : monstersNearby(player, pos);
    }

    static boolean isAnchorOrObelisk(BlockState state) {
        return state.getBlock() instanceof RespawnAnchorBlock || RespawnObelisks.isObelisk(state);
    }

    /**
     * Vanilla's "monsters nearby" test for a bed at {@code pos}, reaching {@value #REST_RANGE} blocks
     * across instead of 8: any monster in range that would keep the player awake. Creative players are
     * never kept awake.
     *
     * <p>One change from vanilla: an enderman only counts while it is after this player. The End is full
     * of calm ones.</p>
     */
    public static boolean monstersNearby(ServerPlayer player, BlockPos pos) {
        if (player.isCreative()) return false;
        return !player.level().getEntitiesOfClass(Monster.class, restArea(pos),
            m -> m.isPreventingPlayerRest(player) && (!(m instanceof EnderMan) || m.getTarget() == player)).isEmpty();
    }

    /**
     * The stricter test for a respawn anchor or obelisk at {@code pos}. {@link Monster} leaves out most of
     * what lives in the Nether and End (magma cubes, ghasts, hoglins, shulkers), so this counts every
     * {@link Enemy}, and any other mob that is after this player. Creative players are never blocked.
     */
    public static boolean hostilesNearby(ServerPlayer player, BlockPos pos) {
        if (player.isCreative()) return false;
        return !player.level().getEntitiesOfClass(Mob.class, restArea(pos), m -> m.isAlive() && blocksRest(
            m.getTarget() == player,
            m instanceof Enemy,
            m instanceof EnderMan || (m instanceof Monster monster && !monster.isPreventingPlayerRest(player))
        )).isEmpty();
    }

    /**
     * Whether one mob in range blocks an anchor or obelisk. Pure, for tests.
     *
     * @param afterPlayer it is targeting the player
     * @param hostile     it is an {@link Enemy}
     * @param calmKind    a hostile that leaves players alone until provoked (enderman, zombified piglin)
     */
    static boolean blocksRest(boolean afterPlayer, boolean hostile, boolean calmKind) {
        return afterPlayer || (hostile && !calmKind);
    }

    /**
     * The area searched around a rest spot. A spot in a carriage is in plot space, which Sable's entity
     * search also looks up at the carriage's place in the world. Pure, for tests.
     */
    static AABB restArea(BlockPos pos) {
        Vec3 c = Vec3.atBottomCenterOf(pos);
        return new AABB(c.x - REST_RANGE, c.y - REST_HEIGHT, c.z - REST_RANGE,
            c.x + REST_RANGE, c.y + REST_HEIGHT, c.z + REST_RANGE);
    }

    /** Where the block at {@code pos} is in the world now, on a moving carriage or not; null when that can't be read. */
    @javax.annotation.Nullable
    public static Vec3 worldSpot(ServerLevel level, BlockPos pos) {
        Vec3 centre = Vec3.atBottomCenterOf(pos);
        ServerSubLevel sub = trainSubLevelAt(level, pos);
        if (sub == null) return centre;
        try {
            var at = sub.logicalPose().transformPosition(new org.joml.Vector3d(centre.x, centre.y, centre.z));
            return new Vec3(at.x, at.y, at.z);
        } catch (RuntimeException e) {
            return null;
        }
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

    private static boolean isBuilderWorld(ServerLevel level) {
        try {
            return level.dimensionTypeRegistration().is(BuilderWorldLayout.BUILDER_DIMENSION_TYPE);
        } catch (Throwable t) {
            return false;
        }
    }
}
