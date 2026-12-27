package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.TrainMotionFreeze;
import games.brennan.dungeontrain.train.TrainTransformProvider;
import games.brennan.dungeontrain.train.Trains;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.joml.primitives.AABBdc;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * When a train should stand still because everyone who could see it is inside one of its rooms.
 *
 * <h2>The problem it removes</h2>
 * <p>A pocket room's corridors — the pair's own and every copy an endless room scatters through its
 * tiles — take a player back to a carriage that is <i>still moving while they are inside</i>. Walk
 * eight rooms out and the train has rolled a long way: out of the chunks that make the crossing
 * instant, out of the simulation bubble, and eventually into Sable's holding store, at which point
 * every corridor in the room is a dead end and the room repeats forever with nowhere else to walk.
 * Everything downstream of that — force-loading the group, asking it back from holding, telling the
 * player to wait — is treatment for a journey that had no reason to happen. Nobody was watching.</p>
 *
 * <p>So the train stops. It costs nothing to stop it: a carriage's position is a pure function of
 * elapsed ticks, and {@link TrainMotionFreeze} simply stops counting them.</p>
 *
 * <h2>Both halves of the rule earn their place</h2>
 * <p><b>Somebody in one of its rooms</b> is what makes stopping right rather than arbitrary — this is
 * a portal rule, not a general "pause when idle" one, and a train nobody is riding for any other
 * reason should keep going.</p>
 *
 * <p><b>Nobody on or near it</b> is what keeps stopping invisible. A second player riding the deck
 * must not have the train halt under them, and a player watching from beside the track must not see
 * it stop dead. Both are cases where the freeze would be a visible fault rather than an invisible
 * saving.</p>
 *
 * <h2>...and it waits for whoever walks back out</h2>
 * <p>Releasing on the footprint test alone starts the train on the very tick a player swaps back
 * onto it — before a client that walked out of a far exit copy has even received the carriage. The
 * train slid out from under exactly such a player (log of 23 Oct 2026), so a frozen train now stays
 * frozen until that player is carried; see {@link PortalArrivalHold}.</p>
 *
 * <h2>Why a player in a room is not "near" their train</h2>
 * <p>A pocket room is stamped in its carriage's <b>own chunk columns</b>, in the basement below the
 * world — that is what makes the crossing seamless. So a player standing at the base tile is directly
 * underneath the train and only a couple of hundred blocks from it in a straight line, and a plain
 * distance test would call them "near" in precisely the situation this exists for. Anyone inside a
 * portal structure is therefore excluded from the proximity half outright: whatever their
 * coordinates, they are not somewhere the train can be seen from.</p>
 */
public final class PortalTrainFreeze {

    /**
     * How close a player outside a room has to be for the train to keep running, in blocks.
     *
     * <p>Generous on purpose. The cost of being too generous is that a train keeps moving while
     * somebody is in a room — the old behaviour, recovered by the force-load ticket — while the cost
     * of being too tight is a train visibly stopping in front of somebody, which reads as a bug. Well
     * past the distance at which a moving carriage is legible against the terrain.</p>
     */
    public static final double NEAR_TRAIN_RANGE = 96.0;

    /**
     * Per level, the players this tick who are inside a portal structure and not on any train — the
     * ones who cannot see a carriage however close Sable thinks they are.
     *
     * <p>Read by {@code PhysicsFreezeController}: a room stands in its carriage's own columns, so a
     * player in it stays inside Sable's tracking radius of every carriage overhead, and "tracked"
     * stopped meaning "watched". Player log of 17 Oct 2026: three minutes in a room with all seven
     * carriages stepping in Rapier above a train this class had already stopped. Kept here so the
     * train stopping and its bodies parking answer the same question the same way.</p>
     */
    private static final Map<ResourceKey<Level>, Set<UUID>> SECLUDED = new HashMap<>();

    private PortalTrainFreeze() {}

    /** True when this player was, as of the last {@link #tick}, in a room and off every train. */
    public static boolean isSecluded(ServerLevel level, UUID player) {
        Set<UUID> secluded = SECLUDED.get(level.dimension());
        return secluded != null && secluded.contains(player);
    }

    /**
     * {@code player} has just swapped back onto the train: stop counting them as secluded now rather
     * than at the next {@link #tick}, so the physics reconcile that runs this same tick — before or
     * after the portal pass, depending on handler order — already counts them as watching.
     */
    public static void noteLeftRoom(ServerPlayer player) {
        Set<UUID> secluded = SECLUDED.get(player.level().dimension());
        if (secluded != null) secluded.remove(player.getUUID());
    }

    /** Forget everything, for a server stop. */
    public static void clear() {
        SECLUDED.clear();
    }

    /**
     * Decide, for every train in the level, whether it should be standing still, and tell
     * {@link TrainMotionFreeze}.
     *
     * <p>Called once per server tick from {@code PortalCarriageEvents}, which is where the occupied
     * pairs have just been worked out for the force-load pass — asking a second time would mean a
     * second walk over every structure to answer a question that has just been answered.</p>
     *
     * @param occupiedPairs pair keys with a player inside their room this tick
     * @param inStructure   is this player inside <i>any</i> portal structure — the exclusion above
     */
    public static void tick(ServerLevel level, List<ServerPlayer> players, CarriageDims dims,
                            Set<Integer> occupiedPairs,
                            BiPredicate<CarriageDims, ServerPlayer> inStructure) {
        Set<UUID> trainsWithOccupiedRooms = trainsOf(occupiedPairs);
        Map<UUID, List<Trains.Carriage>> trains = Trains.byTrainId(level);
        SECLUDED.put(level.dimension(), secludedPlayers(trains, players, dims, inStructure));

        // And a train somebody has just walked back onto stays put until they are aboard: see
        // PortalArrivalHold. Asked every tick, because asking is what releases a hold.
        Set<UUID> heldForArrival = PortalArrivalHold.heldTrains(level, players, level.getGameTime());

        for (Map.Entry<UUID, List<Trains.Carriage>> train : trains.entrySet()) {
            UUID trainId = train.getKey();
            boolean freeze = ((trainsWithOccupiedRooms.contains(trainId)
                || games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions.holdsTrain(trainId))
                && !anyoneWatching(train.getValue(), players, dims, inStructure))
                || heldForArrival.contains(trainId);
            TrainMotionFreeze.setFrozen(trainId, freeze);
        }

        // After the verdicts, so a train frozen this tick starts counting this tick.
        TrainMotionFreeze.tickFrozen();
    }

    /**
     * Players inside a portal structure and on no train's footprint. The footprint outranks the room
     * box here for the same reason it does in {@link #anyoneWatching}: a box that overreaches upward
     * must not read a rider on the deck as hidden away below it.
     */
    private static Set<UUID> secludedPlayers(Map<UUID, List<Trains.Carriage>> trains,
                                             List<ServerPlayer> players, CarriageDims dims,
                                             BiPredicate<CarriageDims, ServerPlayer> inStructure) {
        Set<UUID> secluded = new HashSet<>();
        for (ServerPlayer player : players) {
            if (!inStructure.test(dims, player)) continue;
            if (onAnyTrain(trains, player)) continue;
            secluded.add(player.getUUID());
        }
        return secluded;
    }

    private static boolean onAnyTrain(Map<UUID, List<Trains.Carriage>> trains, ServerPlayer player) {
        for (List<Trains.Carriage> carriages : trains.values()) {
            if (CarriageDeck.isOnTrainFootprint(carriages, player)) return true;
        }
        return false;
    }

    /**
     * The trains these pairs ride on.
     *
     * <p>Read off the group handles {@link PortalPairResidency} already keeps rather than by
     * searching the train registry: a pair whose group has been culled is in no train-side lookup,
     * and that is exactly the pair whose room somebody is standing in.</p>
     */
    private static Set<UUID> trainsOf(Set<Integer> pairKeys) {
        Set<UUID> trains = new HashSet<>(pairKeys.size());
        for (int pairKey : pairKeys) {
            UUID trainId = trainIdOf(pairKey);
            if (trainId != null) trains.add(trainId);
        }
        return trains;
    }

    /** The train a pair's carriage group belongs to, or {@code null} if it is not known. */
    public static UUID trainIdOf(int pairKey) {
        var ship = PortalPairResidency.groupFor(pairKey);
        if (ship == null) return null;
        return ship.getKinematicDriver() instanceof TrainTransformProvider provider
            ? provider.getTrainId()
            : null;
    }

    /**
     * True when somebody outside every portal room is on this train or close enough to watch it.
     *
     * <p>The footprint test comes first and is the strict one — a rider is on the train however far
     * the carriage has drifted from anyone else — and the range test covers the ground beside the
     * track.</p>
     *
     * <p><b>The footprint outranks the room exclusion.</b> A room stands in its carriage's own
     * columns, and a frozen train keeps that carriage parked right over it — so a room box that
     * overreaches upward reads a rider on the deck as still inside, and nothing is ever left to thaw
     * the train. A player on a carriage's own box is riding it, whatever any room box says; one in
     * the room below is under the carriage's floor and does not match.</p>
     */
    private static boolean anyoneWatching(List<Trains.Carriage> carriages, List<ServerPlayer> players,
                                          CarriageDims dims,
                                          BiPredicate<CarriageDims, ServerPlayer> inStructure) {
        for (ServerPlayer player : players) {
            if (CarriageDeck.isOnTrainFootprint(carriages, player)) return true;
            if (inStructure.test(dims, player)) continue;
            if (withinRange(carriages, player, NEAR_TRAIN_RANGE)) return true;
        }
        return false;
    }

    /**
     * Whether {@code player} is with this train: on it, or within {@link #NEAR_TRAIN_RANGE} of it.
     * A player inside one of its rooms is far below it and is NOT counted here; callers that mean
     * them too ask the room index as well. See {@link PortalRoomParty#gather}.
     */
    public static boolean isWithTrain(List<Trains.Carriage> carriages, ServerPlayer player) {
        return CarriageDeck.isOnTrainFootprint(carriages, player)
            || withinRange(carriages, player, NEAR_TRAIN_RANGE);
    }

    /** True when the player is within {@code range} of any of these carriages' boxes. */
    private static boolean withinRange(List<Trains.Carriage> carriages, ServerPlayer player,
                                       double range) {
        double px = player.getX(), py = player.getY(), pz = player.getZ();
        double r2 = range * range;
        for (Trains.Carriage carriage : carriages) {
            AABBdc bb = carriage.ship().worldAABB();
            double dx = axisGap(px, bb.minX(), bb.maxX());
            double dy = axisGap(py, bb.minY(), bb.maxY());
            double dz = axisGap(pz, bb.minZ(), bb.maxZ());
            if (dx * dx + dy * dy + dz * dz <= r2) return true;
        }
        return false;
    }

    /** Distance from {@code v} to the interval {@code [min, max]}, or 0 inside it. */
    private static double axisGap(double v, double min, double max) {
        if (v < min) return min - v;
        if (v > max) return v - max;
        return 0.0;
    }
}
