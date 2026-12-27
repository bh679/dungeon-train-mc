package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.train.Trains;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Everyone a pair's room is rolled for: the players with its train, nearest its carriage first.
 *
 * <p>A room is rolled once and then stands for whoever walks in, so its roll reads every rider with
 * the train rather than whichever one happened to be nearest the carriage when it was built:</p>
 * <ul>
 *   <li>Kid safe if any of them is in Kid mode ({@link #kidSafe}).</li>
 *   <li>Visit rules read the lowest count among them ({@link #lowestVisits}), so nobody skips a
 *       step of an ordered group because a friend has already seen it.</li>
 *   <li>The own-books library is weighted up if any of them is due one, and is the nearest such
 *       rider's ({@link #lead}).</li>
 * </ul>
 * <p>Alone, every one of these is that player's own answer, as it was before.</p>
 *
 * @param riders nearest the carriage first; never null, empty with nobody about
 */
public record PortalRoomParty(List<ServerPlayer> riders) {

    /** Nobody about: the roll ignores visit rules and fits without authors. */
    public static final PortalRoomParty NONE = new PortalRoomParty(List.of());

    public PortalRoomParty {
        riders = List.copyOf(riders);
    }

    /** A party of one, or {@link #NONE} for null. */
    public static PortalRoomParty of(ServerPlayer rider) {
        return rider == null ? NONE : new PortalRoomParty(List.of(rider));
    }

    /**
     * The players with {@code pairKey}'s train: on it, near it, or inside one of its rooms. Falls
     * back to the one nearest {@code (originX, originZ)} when the train is not known or nobody is
     * with it, which is who a room was rolled for before.
     *
     * @param roomOf the pair key of the room a player stands in, or null outside every room
     */
    public static PortalRoomParty gather(ServerLevel level, List<ServerPlayer> players, int pairKey,
                                         double originX, double originZ,
                                         Function<ServerPlayer, Integer> roomOf) {
        Comparator<ServerPlayer> nearestFirst = Comparator.comparingDouble(player -> {
            double dx = player.getX() - originX;
            double dz = player.getZ() - originZ;
            return dx * dx + dz * dz;
        });
        List<ServerPlayer> sorted = new ArrayList<>(players);
        sorted.sort(nearestFirst);
        if (sorted.isEmpty()) return NONE;

        UUID trainId = PortalTrainFreeze.trainIdOf(pairKey);
        List<Trains.Carriage> carriages = trainId == null ? null : Trains.byTrainId(level).get(trainId);
        if (carriages == null) return of(sorted.get(0));

        List<ServerPlayer> with = new ArrayList<>(sorted.size());
        for (ServerPlayer player : sorted) {
            if (PortalTrainFreeze.isWithTrain(carriages, player) || inRoomOf(trainId, roomOf.apply(player))) {
                with.add(player);
            }
        }
        return with.isEmpty() ? of(sorted.get(0)) : new PortalRoomParty(with);
    }

    private static boolean inRoomOf(UUID trainId, Integer roomPairKey) {
        return roomPairKey != null && trainId.equals(PortalTrainFreeze.trainIdOf(roomPairKey));
    }

    public boolean isEmpty() {
        return riders.isEmpty();
    }

    /** The rider nearest the carriage, or null with nobody about. */
    public ServerPlayer nearest() {
        return riders.isEmpty() ? null : riders.get(0);
    }

    /** Whether the room must hold only Kid safe books: somebody it is rolled for is in Kid mode. */
    public boolean kidSafe() {
        return any(riders, ContentModeMirror::isKid);
    }

    /** Whether any rider has written a book this run and not yet met a library of their own. */
    public boolean ownShelfBoostPending() {
        return any(riders, PortalRoomParty::isDue);
    }

    /**
     * The rider whose own page, locale and consent the room's authors are read against: the nearest
     * one due a library of their own, else the nearest. Null with nobody about.
     */
    public ServerPlayer lead() {
        return firstOr(riders, PortalRoomParty::isDue, nearest());
    }

    private static boolean isDue(ServerPlayer rider) {
        return rider.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).ownShelfBoostPending();
    }

    /** True when {@code test} holds for any of {@code riders}; false for none. */
    static <T> boolean any(List<T> riders, Predicate<T> test) {
        for (T rider : riders) {
            if (test.test(rider)) return true;
        }
        return false;
    }

    /** The first of {@code nearestFirst} passing {@code test}, else {@code fallback}. */
    static <T> T firstOr(List<T> nearestFirst, Predicate<T> test, T fallback) {
        for (T rider : nearestFirst) {
            if (test.test(rider)) return rider;
        }
        return fallback;
    }

    /**
     * One view over several riders' visit counts: each room's lowest count among them. Null for no
     * views, which is what tells a roll to ignore visit rules.
     */
    static ToIntFunction<String> lowestVisits(List<ToIntFunction<String>> views) {
        if (views.isEmpty()) return null;
        if (views.size() == 1) return views.get(0);
        List<ToIntFunction<String>> all = List.copyOf(views);
        return room -> {
            int lowest = Integer.MAX_VALUE;
            for (ToIntFunction<String> view : all) lowest = Math.min(lowest, view.applyAsInt(room));
            return lowest;
        };
    }
}
