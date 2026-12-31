package games.brennan.dungeontrain.portal;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.PortalRoomTemplateStore;
import games.brennan.dungeontrain.portal.tribute.TributeRooms;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantRegistry;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;

/**
 * Lets a pair stand another world's room, turned half a circle, in place of the room it would have
 * rolled.
 *
 * <h2>How it is used</h2>
 * <p>{@link #offer} hands a pair the other world's room: its name, the settings that world stands it
 * with, and its captured box. The room is turned and checked there and then. A pair that has never
 * stood a room takes the copy the next time it plans ({@link #planFor}, asked by
 * {@code PortalCarriageEvents.ensureStructure} before it rolls), and stamps it down the same path a
 * drifted or remembered room takes. A copy that cannot be used is refused with a {@link Refusal}
 * and the pair rolls its own room exactly as it always has.</p>
 *
 * <h2>As if the pair never rolled</h2>
 * <p>A pair that takes a copy is never planned from its own roll, so nothing that roll writes is
 * written: no author lock or remembered author pick, no visit-ruled pick or rider reservation, no
 * own-books library used up, no drifted-room lease, no fresh drifting room registered, no tribute
 * room swapped in, and no visit counted for walking in ({@link #isCopy} is what the last three ask).
 * What is written is that the pair stands a copy ({@code DungeonTrainWorldData#turnedCopyPair}) and
 * the copy itself, in room memory under the other world's room name, so a restart or an eviction
 * lays the same room back.</p>
 *
 * <p>Server thread only, like the structure maps it works beside.</p>
 */
public final class PortalTurnedCopies {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Between the room name and the settings tag in the world's record; in neither of them. */
    private static final String RECORD_SEPARATOR = "|";

    /** Why a copy was not used. */
    public enum Refusal {
        /** The pair already stands, or once stood, a room of its own. */
        ALREADY_ROOMED("the pair already has a room of its own"),
        /** This world has no room of that name, or its room of that name is another size. */
        UNKNOWN_ROOM("this world has no such room at that size"),
        /** A player's tribute room: not shared this way yet. */
        TRIBUTE_ROOM("tribute rooms are not copied"),
        /** The editor's test rig is stamping this pair. */
        TEST_PAIR("the pair is the editor's test rig"),
        /** The room is not one bounded box: it repeats, or opens onto a plain or a bridge. */
        UNBOUNDED_ROOM("the room is not one bounded box"),
        /** The room moves its exit or lays extra corridors. */
        EXITS_MOVED("the room moves or adds exits"),
        /** The snapshot is not a room's box. */
        BAD_SNAPSHOT("the snapshot is not a room"),
        /** The box is not one this world can stand: too tall for its lane, or outside the size limits. */
        SIZE_NOT_LEGAL("the room does not fit this world"),
        /** A door cannot be put where the turned room needs it. */
        DOOR_LINE("the turned room's door cannot meet the hallway");

        private final String why;

        Refusal(String why) {
            this.why = why;
        }

        public String why() {
            return why;
        }
    }

    /** {@link #offer}'s answer: taken, or refused and why. */
    public record Verdict(@Nullable Refusal refusal, @Nullable PortalTurnedCopy copy) {

        static Verdict refused(Refusal refusal) {
            return new Verdict(refusal, null);
        }

        public boolean accepted() {
            return refusal == null;
        }
    }

    /** Copies waiting for their pair's first stamp. */
    private static final Map<Integer, PortalTurnedCopy> PENDING = new HashMap<>();

    /** A copy for whichever pair plans next (the dev command), and the pair it was captured in. */
    @Nullable
    private static PortalTurnedCopy pendingForNext;
    private static int pendingNotFor;

    private PortalTurnedCopies() {}

    // ---- the entry point ----

    /**
     * Hand pair {@code pairKey} another world's room to stand in place of its own.
     *
     * <p>Call when the copy arrives, before the pair's first stamp. A pair that has a room already
     * refuses it; so does the pair's first plan, later, if the room turns out not to fit the lane
     * the pair gets. Either way the pair then rolls its own room.</p>
     *
     * @param roomName     the room's name in the other world
     * @param hostSettings the settings the other world's pair stands it with (its structure's)
     * @param hostSnapshot the room box as the other world captured it, not turned
     * @param hostId       dashless uuid of the other world's player, "" when not known
     */
    public static Verdict offer(ServerLevel level, int pairKey, String roomName,
                                PortalRoomSettings hostSettings, CompoundTag hostSnapshot, String hostId) {
        boolean roomed = isCopy(level, pairKey) || hasOwnRoom(level, pairKey)
            || games.brennan.dungeontrain.event.PortalCarriageEvents.portalStructureOrigin(pairKey) != null;
        Verdict verdict = roomed ? Verdict.refused(Refusal.ALREADY_ROOMED)
            : PortalTestSession.isTestStamp(pairKey) ? Verdict.refused(Refusal.TEST_PAIR)
            : make(level, roomName, hostSettings, hostSnapshot, hostId);
        if (verdict.accepted()) PENDING.put(pairKey, verdict.copy());
        log(pairKey, roomName, verdict);
        return verdict;
    }

    /** As {@link #offer}, to whichever pair but {@code notPairKey} next plans a room. For the dev command. */
    public static Verdict offerToNext(ServerLevel level, int notPairKey, String roomName,
                                      PortalRoomSettings hostSettings, CompoundTag hostSnapshot, String hostId) {
        Verdict verdict = make(level, roomName, hostSettings, hostSnapshot, hostId);
        if (verdict.accepted()) {
            pendingForNext = verdict.copy();
            pendingNotFor = notPairKey;
        }
        LOGGER.info("[DungeonTrain] turned copy of '{}' for the next pair to plan: {}", roomName,
            verdict.accepted() ? "waiting" : "refused, " + verdict.refusal().why());
        return verdict;
    }

    /** Take back a copy pair {@code pairKey} has not stamped yet. A stamped one stays. */
    public static void withdraw(int pairKey) {
        PENDING.remove(pairKey);
    }

    /** Whether pair {@code pairKey} stands a turned copy rather than a room it rolled. */
    public static boolean isCopy(ServerLevel level, int pairKey) {
        return DungeonTrainWorldData.get(level).turnedCopyPair(pairKey) != null;
    }

    /**
     * True when {@code structure} is pair {@code pairKey}'s copy, on its first stamp as much as on
     * any later one — {@link #isCopy} is not true until the first stamp is down.
     */
    public static boolean standsCopy(ServerLevel level, int pairKey, PortalStructure structure) {
        if (isCopy(level, pairKey)) return true;
        PortalRoomBlob blob = structure.blob();
        if (blob == null) return false;
        PortalTurnedCopy waiting = PENDING.get(pairKey);
        return (waiting != null && waiting.snapshot() == blob.snapshot())
            || (pendingForNext != null && pendingForNext.snapshot() == blob.snapshot());
    }

    // ---- the checks ----

    private static Verdict make(ServerLevel level, String roomName, PortalRoomSettings hostSettings,
                                CompoundTag hostSnapshot, String hostId) {
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        Vec3i here = TrackVariantRegistry.contains(TrackKind.PORTAL_ROOM, roomName)
            ? PortalRoomTemplateStore.sizeOf(level, roomName, dims) : null;
        Refusal refusal = check(roomName, hostSettings, hostSnapshot, dims, here);
        if (refusal != null) return Verdict.refused(refusal);
        PortalTurnedCopy copy = PortalTurnedCopy.of(roomName, hostSettings, hostSnapshot, hostId, dims,
            level.holderLookup(Registries.BLOCK));
        return copy == null ? Verdict.refused(Refusal.DOOR_LINE) : new Verdict(null, copy);
    }

    /**
     * Why this room cannot be copied into a world of {@code dims}, or null when it can.
     *
     * @param sizeHere the size this world stands a room of that name at, or null when it has none
     */
    @Nullable
    static Refusal check(String roomName, PortalRoomSettings hostSettings, CompoundTag hostSnapshot,
                         CarriageDims dims, @Nullable Vec3i sizeHere) {
        if (roomName == null || hostSettings == null || hostSnapshot == null) return Refusal.BAD_SNAPSHOT;
        if (TributeRooms.TEMPLATE.equals(roomName)) return Refusal.TRIBUTE_ROOM;
        PortalRoomMode mode = hostSettings.mode();
        if (mode.tiles() || mode.laysGroundPlain() || mode.laysPlankBridge()) return Refusal.UNBOUNDED_ROOM;
        if (hostSettings.effectiveExits().kind() != PortalRoomExits.Kind.OFF) return Refusal.EXITS_MOVED;
        Vec3i size = new Vec3i(hostSnapshot.getInt("l"), hostSnapshot.getInt("h"), hostSnapshot.getInt("w"));
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0
                || !hostSnapshot.contains("cells", Tag.TAG_LIST)) {
            return Refusal.BAD_SNAPSHOT;
        }
        if (sizeHere == null || !sizeHere.equals(size)) return Refusal.UNKNOWN_ROOM;
        if (!PortalRoomLayout.clampSize(dims, size).equals(size)) return Refusal.SIZE_NOT_LEGAL;
        if (PortalTurnedCopy.turnedSettings(hostSettings, dims, size) == null) return Refusal.DOOR_LINE;
        return null;
    }

    /** Whether the world's save says pair {@code pairKey} has rolled, or been in, a room of its own. */
    private static boolean hasOwnRoom(ServerLevel level, int pairKey) {
        DungeonTrainWorldData data = DungeonTrainWorldData.get(level);
        return data.visitRuledPick(pairKey) != null
            || data.authorRoomPick(pairKey) != null
            || data.isOwnShelfPair(pairKey)
            || PortalRoomMemory.remembers(level, pairKey);
    }

    // ---- planning and stamping (PortalCarriageEvents.ensureStructure) ----

    /**
     * The structure a pair that has never stood a room plans from a copy, or null to roll its own.
     *
     * <p>Asked every tick until the pair stamps, so it takes nothing and reads no file: the copy
     * stays waiting until {@link #onStamped}. Answers a pair that stood a copy before a restart too,
     * from the world's record; that structure carries no blob, and the caller lays the room back
     * from room memory as it does for any pair it has stood before.</p>
     *
     * @param entryOrigin where the pair's entry hallway would stand
     * @param region      the sealed space the pair is being stamped into
     */
    @Nullable
    public static PortalStructure planFor(ServerLevel level, CarriageDims dims, BlockPos entryOrigin,
                                          int pairKey, PortalTwinRegion region) {
        PortalTurnedCopy copy = PENDING.get(pairKey);
        boolean forNext = false;
        if (copy == null && pendingForNext != null && pairKey != pendingNotFor
                && !PortalTestSession.isTestStamp(pairKey)) {
            copy = pendingForNext;
            forNext = true;
        }
        if (copy == null) return restoredFor(level, dims, entryOrigin, pairKey);

        Refusal refusal = hasOwnRoom(level, pairKey) ? Refusal.ALREADY_ROOMED
            : !PortalCarriageBuilder.heldInRegion(region, copy.size()).equals(copy.size()) ? Refusal.SIZE_NOT_LEGAL
            : null;
        if (refusal != null) {
            // A copy for the next pair waits for a pair that can take it; one for this pair is done.
            if (!forNext) {
                PENDING.remove(pairKey);
                log(pairKey, copy.roomName(), Verdict.refused(refusal));
            }
            return null;
        }
        return structureOf(level, entryOrigin, pairKey, copy.roomName(), copy.settings(), copy.size(), copy.blob());
    }

    /** The pair's copy from before a restart, without its blocks, or null: it rolls its own room. */
    @Nullable
    private static PortalStructure restoredFor(ServerLevel level, CarriageDims dims, BlockPos entryOrigin,
                                               int pairKey) {
        String record = DungeonTrainWorldData.get(level).turnedCopyPair(pairKey);
        if (record == null) return null;
        int cut = record.indexOf(RECORD_SEPARATOR);
        String roomName = cut < 0 ? record : record.substring(0, cut);
        if (!TrackVariantRegistry.contains(TrackKind.PORTAL_ROOM, roomName)) {
            lost(level, pairKey);
            return null;
        }
        PortalRoomSettings settings = PortalRoomSettings.parse(cut < 0 ? null : record.substring(cut + 1));
        return structureOf(level, entryOrigin, pairKey, roomName, settings,
            PortalRoomTemplateStore.sizeOf(level, roomName, dims), null);
    }

    private static PortalStructure structureOf(ServerLevel level, BlockPos entryOrigin, int pairKey,
                                               String roomName, PortalRoomSettings settings, Vec3i size,
                                               PortalRoomBlob blob) {
        // The hallways are this world's own, so their shape is drawn as for any pair of this key.
        return new PortalStructure(entryOrigin, roomName, size, settings, PortalRoomTiling.base(),
            PortalExitCopies.NONE, PortalRoomTiling.Tile.BASE,
            PortalCarriageSelection.corridorKindFor(level, pairKey), PortalStructure.NO_SALT, blob);
    }

    /**
     * Pair {@code pairKey} has just stamped what {@link #planFor} planned. For a copy handed over
     * this session, records that the pair stands a copy and keeps the copy in room memory, so the
     * same room is laid back after a restart, an eviction or a relocation.
     */
    public static void onStamped(ServerLevel level, int pairKey, PortalStructure stamped) {
        PortalRoomBlob blob = stamped.blob();
        boolean taken = PENDING.remove(pairKey) != null;
        if (!taken && pendingForNext != null && blob != null && blob.snapshot() == pendingForNext.snapshot()) {
            pendingForNext = null;
            taken = true;
        }
        if (!taken || blob == null) return; // laid back from memory: already on record
        DungeonTrainWorldData.get(level).rememberTurnedCopyPair(pairKey,
            stamped.roomName() + RECORD_SEPARATOR + stamped.settings().toTag());
        PortalRoomMemory.markTouched(pairKey);
        PortalRoomMemory.remember(level, pairKey, stamped.roomName(), blob.snapshot());
        LOGGER.info("[DungeonTrain] Portal pair {} stands a turned copy of '{}' ({}x{}x{}) in place of its own room",
            pairKey, stamped.roomName(), stamped.roomSize().getX(), stamped.roomSize().getY(),
            stamped.roomSize().getZ());
    }

    /** A pair that turned out to have a room already gives up the copy waiting for it. */
    public static void alreadyRoomed(int pairKey) {
        PortalTurnedCopy waiting = PENDING.remove(pairKey);
        if (waiting != null) log(pairKey, waiting.roomName(), Verdict.refused(Refusal.ALREADY_ROOMED));
    }

    /**
     * Pair {@code pairKey}'s copy can no longer be laid back: its remembered room is gone. The pair
     * stops being a copy and rolls a room of its own the next time it plans.
     */
    public static void lost(ServerLevel level, int pairKey) {
        DungeonTrainWorldData.get(level).forgetTurnedCopyPair(pairKey);
        LOGGER.warn("[DungeonTrain] Portal pair {} stood a turned copy that is no longer remembered; "
            + "it rolls its own room", pairKey);
    }

    /** Forget every copy still waiting. The server is stopping; what was stamped is in the save. */
    public static void clear() {
        PENDING.clear();
        pendingForNext = null;
    }

    private static void log(int pairKey, String roomName, Verdict verdict) {
        LOGGER.info("[DungeonTrain] turned copy of '{}' for portal pair {}: {}", roomName, pairKey,
            verdict.accepted() ? "waiting for its first stamp" : "refused, " + verdict.refusal().why());
    }
}
