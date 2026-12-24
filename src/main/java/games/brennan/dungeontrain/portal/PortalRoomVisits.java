package games.brennan.dungeontrain.portal;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.TrackVariantGroupStore;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantGroup;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.ToIntFunction;

/**
 * One player's visits to dimensional sub-variants whose group carries visit rules (ordered steps,
 * seen again, weight after the Xth visit — {@link games.brennan.dungeontrain.track.variant.VisitRules}).
 *
 * <p><b>What counts as a visit:</b> being swapped into the pair's twin, once per pair per player.
 * Counts live on the player ({@link ModDataAttachments#PORTAL_ROOM_VISITS}, kept across deaths) and
 * are mirrored across worlds by {@link GlobalRoomVisits}: every run is a new world, and without the
 * mirror each run would start at the group's first step again. Login merges the two.</p>
 *
 * <p><b>Reservations:</b> a room rolled for a rider and stamped, but not yet walked into, counts as
 * visited for that rider's next rolls — two dimensional carriages planned before the player reaches
 * either must not both be the lobby. Kept on the player with the counted marks
 * ({@link PortalRoomPairMarks}), so a save and quit keeps them; they stay in their world. An evicted
 * pair keeps its room and may come back, so it keeps its reservation and counted mark too.</p>
 *
 * <p><b>Restart:</b> a pair whose room came out of a visit-ruled roll is remembered in
 * {@link DungeonTrainWorldData#visitRuledPick}, so re-planning after a restart lands on the same room.</p>
 */
public final class PortalRoomVisits {

    private static final Logger LOGGER = LogUtils.getLogger();

    private PortalRoomVisits() {}

    /** Whether {@code room} is rolled through a group that uses visit rules — as its parent or a member. */
    public static boolean isRuled(String room) {
        if (room == null) return false;
        Optional<TrackVariantGroup> own = TrackVariantGroupStore.get(TrackKind.PORTAL_ROOM, room);
        if (own.isPresent() && own.get().usesVisitRules()) return true;
        return TrackVariantGroupStore.findParentOf(TrackKind.PORTAL_ROOM, room)
            .flatMap(parent -> TrackVariantGroupStore.get(TrackKind.PORTAL_ROOM, parent))
            .map(TrackVariantGroup::usesVisitRules)
            .orElse(false);
    }

    /** {@code player}'s stored visit counts. */
    public static Map<String, Integer> counts(ServerPlayer player) {
        return player.getData(ModDataAttachments.PORTAL_ROOM_VISITS.get());
    }

    private static PortalRoomPairMarks marks(ServerPlayer player) {
        return player.getData(ModDataAttachments.PORTAL_ROOM_PAIR_MARKS.get());
    }

    private static void setMarks(ServerPlayer player, PortalRoomPairMarks next, PortalRoomPairMarks current) {
        if (next != current) player.setData(ModDataAttachments.PORTAL_ROOM_PAIR_MARKS.get(), next);
    }

    /**
     * The visit counts a roll for {@code rider} at {@code pairKey} reads: stored visits plus one for
     * each room reserved for them at another pair. {@code null} with no rider — the roll then
     * ignores visit rules.
     */
    public static ToIntFunction<String> viewFor(ServerPlayer rider, int pairKey) {
        if (rider == null) return null;
        return view(counts(rider), marks(rider), pairKey);
    }

    /**
     * {@link #viewFor(ServerPlayer, int)} for everyone a room is rolled for: each room's lowest
     * count among them, so a group lands on the step its newest member is due. {@code null} for an
     * empty party.
     */
    public static ToIntFunction<String> viewFor(PortalRoomParty party, int pairKey) {
        java.util.List<ToIntFunction<String>> views = new java.util.ArrayList<>(party.riders().size());
        for (ServerPlayer rider : party.riders()) views.add(viewFor(rider, pairKey));
        return PortalRoomParty.lowestVisits(views);
    }

    /** {@link #viewFor} over plain inputs. */
    static ToIntFunction<String> view(Map<String, Integer> stored, PortalRoomPairMarks marks, int pairKey) {
        Map<String, Integer> reserved = marks.reservedCountsExcept(pairKey);
        return room -> stored.getOrDefault(room, 0) + reserved.getOrDefault(room, 0);
    }

    /** A pair's room is standing: remember a visit-ruled roll and reserve it for everyone it was rolled for. */
    public static void onStamped(ServerLevel level, int pairKey, String room, PortalRoomParty party) {
        if (!isRuled(room)) return;
        DungeonTrainWorldData.get(level).rememberVisitRuledPick(pairKey, room);
        for (ServerPlayer rider : party.riders()) {
            PortalRoomPairMarks current = marks(rider);
            setMarks(rider, current.reserveUnlessCounted(pairKey, room), current);
        }
    }

    /** {@code player} was swapped into {@code pairKey}'s twin, which stands {@code room}. */
    public static void onEntered(ServerPlayer player, int pairKey, String room) {
        PortalRoomPairMarks current = marks(player);
        PortalRoomPairMarks next = current.release(pairKey);
        if (!isRuled(room) || next.isCounted(pairKey, room)) {
            setMarks(player, next, current);
            return;
        }
        setMarks(player, next.markCounted(pairKey, room), current);
        Map<String, Integer> counts = increment(counts(player), room);
        player.setData(ModDataAttachments.PORTAL_ROOM_VISITS.get(), counts);
        GlobalRoomVisits.merge(player.getUUID(), counts);
        LOGGER.info("[DungeonTrain] Room visit counted: player={} pair {} room '{}' (now {})",
            player.getName().getString(), pairKey, room, counts.get(room));
    }

    /**
     * {@code player} joined this world: carry their visits from earlier worlds in, and this world's
     * out. A Free Play run counts too — a visit is no reward, and the player has seen the room.
     */
    public static void onLogin(ServerPlayer player) {
        Map<String, Integer> world = counts(player);
        Map<String, Integer> merged = GlobalRoomVisits.mergeCounts(world, GlobalRoomVisits.read(player.getUUID()));
        if (!merged.equals(world)) {
            player.setData(ModDataAttachments.PORTAL_ROOM_VISITS.get(), merged);
            LOGGER.info("[DungeonTrain] Room visits carried in from earlier worlds for {}: {}",
                player.getName().getString(), merged);
        }
        GlobalRoomVisits.merge(player.getUUID(), merged);
    }

    /** {@code counts} with {@code room} one higher — a new map, the attachment is never mutated. */
    static Map<String, Integer> increment(Map<String, Integer> counts, String room) {
        Map<String, Integer> next = new HashMap<>(counts);
        next.merge(room, 1, Integer::sum);
        return Map.copyOf(next);
    }

    /** Wipe {@code player}'s visit counts, here and in the cross-world copy (debug command). */
    public static void reset(ServerPlayer player) {
        player.setData(ModDataAttachments.PORTAL_ROOM_VISITS.get(), Map.of());
        player.setData(ModDataAttachments.PORTAL_ROOM_PAIR_MARKS.get(), PortalRoomPairMarks.EMPTY);
        try {
            GlobalRoomVisits.deleteFor(player.getUUID());
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Couldn't delete the cross-world room visits of {}: {}",
                player.getName().getString(), e.toString());
        }
    }
}
