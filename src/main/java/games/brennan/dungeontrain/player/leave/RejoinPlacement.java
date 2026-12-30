package games.brennan.dungeontrain.player.leave;

import games.brennan.dungeontrain.cheat.ProtectionHolds;
import games.brennan.dungeontrain.event.PlayerJoinEvents;
import games.brennan.dungeontrain.event.PlayerJoinEvents.FlatbedTarget;
import games.brennan.dungeontrain.portal.PortalCarriageSelection;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.train.TrainCarriageAppender;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.joml.Vector3dc;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Where a player joining a train world lands, when it is not the front of the train.
 *
 * <ul>
 *   <li><b>Their body still stands:</b> in it.</li>
 *   <li><b>They left from a carriage of a train that still runs:</b> the front pad nearest that
 *       carriage, in the dimension they left from. Its carriages are woken first when asleep.</li>
 *   <li><b>Nothing to go back to</b> (a first join, a restarted server): beside the party member who
 *       has travelled the fewest carriages ({@link #besideParty}), so nobody skips the train by
 *       joining.</li>
 * </ul>
 *
 * <p>With none of those, {@code PlayerJoinEvents} keeps its front pad.</p>
 */
public final class RejoinPlacement {

    /** How long a join waits for the carriage a player left to come back from storage. */
    static final int WAKE_WAIT_TICKS = 100;
    /** One wake request every this many ticks while waiting. */
    private static final int WAKE_PERIOD_TICKS = 20;
    /** How long each waiting tick keeps the player from harm; renewed while they wait. */
    private static final int WAIT_HOLD_TICKS = 40;

    /** Sub-levels already asked back for a waiting player, so a miss is not asked for twice. */
    private static final Map<UUID, Set<UUID>> WAKE_TRIED = new ConcurrentHashMap<>();

    private RejoinPlacement() {}

    public enum Kind { NONE, WAIT, TARGET }

    /** The answer for one join tick. {@code level}, {@code target} and {@code yaw} are set for {@link Kind#TARGET}. */
    public record Result(Kind kind, @Nullable ServerLevel level, @Nullable FlatbedTarget target, float yaw) {
        static final Result NONE = new Result(Kind.NONE, null, null, 0.0f);
        static final Result WAIT = new Result(Kind.WAIT, null, null, 0.0f);
    }

    /** A party member a new player could land beside. */
    public record Member(double x, int travelled) {}

    /** Forget a player's wake requests: they were placed, or they left. */
    public static void forget(UUID player) {
        WAKE_TRIED.remove(player);
    }

    /**
     * Where {@code player} goes back to, if anywhere. {@code forwardYaw} is the facing for a pad.
     */
    public static Result resolve(ServerPlayer player, DungeonTrainWorldData data, int ticksWaited, float forwardYaw) {
        MinecraftServer server = player.getServer();
        if (server == null) return Result.NONE;
        LeftBodies.Entry entry = LeftBodies.get(server).get(player.getUUID());
        LastTrainSpot spot = entry != null ? entry.spot()
            : player.hasData(ModDataAttachments.LAST_TRAIN_SPOT.get())
                ? player.getData(ModDataAttachments.LAST_TRAIN_SPOT.get()) : null;
        if (spot == null || !spot.isReal() || spot.levelKey() == null) return Result.NONE;
        ServerLevel level = server.getLevel(spot.levelKey());
        if (level == null) return Result.NONE;

        if (entry != null && entry.state() == LeftBodies.State.STANDING) {
            Entity body = level.getEntity(entry.bodyId());
            if (body != null && body.isAlive()) {
                return new Result(Kind.TARGET, level,
                    new FlatbedTarget(body.getX(), body.getY(), body.getZ()), body.getYRot());
            }
        }

        Trains.Carriage group = groupOf(level, spot.trainId(), spot.carriage());
        if (group != null) {
            Vector3dc centre = group.provider().getCanonicalPos();
            if (centre == null) return waitOrGiveUp(player, ticksWaited);
            FlatbedTarget pad = PlayerJoinEvents.findNearestFrontPadTarget(level, data, centre.x(),
                pIdx -> PortalCarriageSelection.isPortalGroup(level, pIdx));
            return pad == null ? Result.NONE : new Result(Kind.TARGET, level, pad, forwardYaw);
        }
        // The train they left was rebuilt by a server start: nothing to go back to.
        if (Trains.knownGroups(spot.trainId()).isEmpty()) return Result.NONE;
        if (ticksWaited >= WAKE_WAIT_TICKS) return Result.NONE;
        if (ticksWaited % WAKE_PERIOD_TICKS == 0) {
            Set<UUID> tried = WAKE_TRIED.computeIfAbsent(player.getUUID(), k -> new HashSet<>());
            TrainCarriageAppender.wakeHeldGroup(level, spot.trainId(), spot.carriage(), tried);
        }
        return waiting(player);
    }

    private static Result waitOrGiveUp(ServerPlayer player, int ticksWaited) {
        return ticksWaited >= WAKE_WAIT_TICKS ? Result.NONE : waiting(player);
    }

    /** Still where they logged out, with the train long gone from under them: nothing hurts them meanwhile. */
    private static Result waiting(ServerPlayer player) {
        ProtectionHolds.hold(player, ProtectionHolds.Reason.PLACEMENT, WAIT_HOLD_TICKS);
        return Result.WAIT;
    }

    /** The loaded carriage group of {@code trainId} that holds carriage number {@code carriage}, or {@code null}. */
    @Nullable
    public static Trains.Carriage groupOf(ServerLevel level, UUID trainId, int carriage) {
        for (Trains.Carriage group : Trains.allCarriages(level)) {
            if (trainId.equals(group.provider().getTrainId()) && group.provider().containsPIdx(carriage)) {
                return group;
            }
        }
        return null;
    }

    /**
     * The front pad nearest the party member who has travelled the fewest carriages, for a player
     * with nowhere of their own to go back to. {@code null} when nobody else is riding this train.
     */
    @Nullable
    public static FlatbedTarget besideParty(ServerPlayer joiner, ServerLevel trainLevel, DungeonTrainWorldData data) {
        List<Member> members = new ArrayList<>();
        for (ServerPlayer other : trainLevel.players()) {
            if (other == joiner || !other.isAlive() || other.isSpectator()) continue;
            if (PlayerJoinEvents.isPlacementPending(other.getUUID())) continue;
            if (TrainCarriageAppender.groupAt(trainLevel, other) == null) continue;
            members.add(new Member(other.getX(),
                other.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).travelledCarriageIndex()));
        }
        Member pick = leastTravelled(members);
        if (pick == null) return null;
        return PlayerJoinEvents.findNearestFrontPadTarget(trainLevel, data, pick.x(),
            pIdx -> PortalCarriageSelection.isPortalGroup(trainLevel, pIdx));
    }

    /**
     * Pure: the member who has travelled the fewest carriages, in either direction along the train.
     * A tie goes to the one further back (lower X: the train runs towards +X).
     */
    @Nullable
    static Member leastTravelled(List<Member> members) {
        Member best = null;
        for (Member m : members) {
            if (best == null) {
                best = m;
                continue;
            }
            int a = Math.abs(m.travelled());
            int b = Math.abs(best.travelled());
            if (a < b || (a == b && m.x() < best.x())) best = m;
        }
        return best;
    }
}
