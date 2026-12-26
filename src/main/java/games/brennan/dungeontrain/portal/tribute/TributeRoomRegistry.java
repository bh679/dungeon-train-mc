package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.portal.PortalCarriageBuilder;
import games.brennan.dungeontrain.portal.PortalCarriageLayout;
import games.brennan.dungeontrain.portal.PortalStructure;
import games.brennan.dungeontrain.portal.PortalTwinSpace;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Every tribute room standing on a live train right now, by pair key: where its room box is and whose
 * it is. What the build rule ({@code TributeRoomGuard}) asks: look-only, except for its owner.
 *
 * <p>Server memory, kept in step with the portal structures: written when a pair is stamped
 * (relocations included) and dropped when the structure goes.</p>
 */
public final class TributeRoomRegistry {

    /** One standing tribute room. {@code found}: a stranger's, from the relay, which nobody may change, its owner included. */
    public record Standing(int pairKey, ResourceKey<Level> dimension, BoundingBox room, String owner, String key, boolean found) {

        /** The room's lowest corner: where its room-local offsets count from. */
        public BlockPos origin() {
            return new BlockPos(room.minX(), room.minY(), room.minZ());
        }

        public Vec3i size() {
            return new Vec3i(room.getXSpan(), room.getYSpan(), room.getZSpan());
        }
    }

    private static final Map<Integer, Standing> STANDING = new ConcurrentHashMap<>();
    /**
     * Whose room each pair last stood, kept after the pair goes. A room a player has been in is carried
     * (or remembered) as a bare live copy with no owner; this puts the owner back on it, so it is still
     * theirs to build in, and still dressed and tuned as theirs, wherever it is stamped next.
     */
    private static final Map<Integer, String> OWNER_BY_PAIR = new ConcurrentHashMap<>();

    private TributeRoomRegistry() {}

    /** A pair's structure is down: remember it when it is a tribute room, forget it when it is not. */
    public static void onStructureStamped(ServerLevel level, int pairKey, PortalStructure structure, CarriageDims dims) {
        if (!TributeRooms.TEMPLATE.equals(structure.roomName())) {
            STANDING.remove(pairKey);
            TributeRoomLiveEdits.onRoomChanged(pairKey, "");
            TributeRoomGuestBlocks.onRoomGone(pairKey);
            return;
        }
        PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
        BlockPos origin = structure.roomOrigin(dims, layout);
        Vec3i size = structure.roomSize();
        BoundingBox room = BoundingBox.fromCorners(origin, origin.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1));
        TributeRoomFloor.lay(level, origin, size);
        String owner = structure.blob() == null ? "" : structure.blob().owner();
        String key = TributeRoomKeys.keyFor(level, null);
        TributeRoomBlob found = FoundTributeRooms.of(level, pairKey);
        STANDING.put(pairKey, new Standing(pairKey, level.dimension(), room, owner, key, found != null));
        if (!owner.isEmpty()) OWNER_BY_PAIR.put(pairKey, owner);
        // One of this server's own rooms goes in the world's data as well: this map does not outlive the
        // server, the remembered room does. A stranger's is already there, as the pair's pick.
        if (!owner.isEmpty() && found == null) {
            games.brennan.dungeontrain.world.DungeonTrainWorldData.get(level).rememberTributeRoomOwner(pairKey, owner);
        }
        // The same owner's room moved on keeps what they placed in it; anything else starts afresh.
        TributeRoomLiveEdits.onRoomChanged(pairKey, owner);
        if (!owner.isEmpty()) {
            // The name only: reading a full room for it would hold the server up at every stamp.
            String name = (found != null ? java.util.Optional.of(found.ownerName()) : TributeRoomStore.ownerName(owner, key))
                .filter(n -> !n.isBlank()).orElseGet(() -> TributeRoomHeads.nameFor(level, owner));
            TributeRoomHeads.dress(level, origin, size, owner, name);
            games.brennan.dungeontrain.compat.vista.TvBlocks.tuneTributeTvs(level, room);
        }
        TributeTvButton.place(level, room);
        games.brennan.dungeontrain.tribute.TributeRoomChests.ensure(level, room, dims);
    }

    /** The pair's room is about to be erased: what its owner built is saved first, while it can be read. */
    public static void onStructureGone(int pairKey) {
        TributeRoomLiveEdits.onRoomGone(pairKey);
        TributeRoomGuestBlocks.onRoomGone(pairKey);
        STANDING.remove(pairKey);
    }

    /** Whether a room of {@code owner} (dashless) stands anywhere on the train. */
    static boolean isStanding(String owner) {
        return STANDING.values().stream().anyMatch(s -> s.owner().equals(owner));
    }

    /** The room standing for {@code pairKey}, or null. */
    @Nullable
    public static Standing byPair(int pairKey) {
        return STANDING.get(pairKey);
    }

    /**
     * {@code blob} with the pair's last owner put back on it, when it is a tribute room carried or
     * remembered as a bare live copy; {@code blob} itself otherwise (null stays null).
     */
    @Nullable
    public static games.brennan.dungeontrain.portal.PortalRoomBlob withOwner(ServerLevel level, int pairKey, PortalStructure planned,
                                                                         @Nullable games.brennan.dungeontrain.portal.PortalRoomBlob blob) {
        if (blob == null || !blob.owner().isEmpty() || blob.isLeased() || !TributeRooms.TEMPLATE.equals(planned.roomName())) return blob;
        TributeRoomBlob found = FoundTributeRooms.of(level, pairKey);
        String owner = ownerFor(pairKey, found == null ? null : found.owner(),
            key -> games.brennan.dungeontrain.world.DungeonTrainWorldData.get(level).tributeRoomOwner(key));
        return owner == null ? blob : games.brennan.dungeontrain.portal.PortalRoomBlob.live(blob.snapshot(), owner);
    }

    /**
     * Whose room {@code pairKey} stands: the relay room's owner when it stands one, else the owner it stood
     * this session, else the one {@code saved} holds from before a restart (null when nobody).
     */
    @Nullable
    static String ownerFor(int pairKey, @Nullable String foundOwner, java.util.function.IntFunction<String> saved) {
        if (foundOwner != null) return foundOwner;
        String owner = OWNER_BY_PAIR.get(pairKey);
        if (owner != null) return owner;
        String kept = saved.apply(pairKey);
        if (kept == null || kept.isEmpty()) return null;
        OWNER_BY_PAIR.put(pairKey, kept);
        return kept;
    }

    /** Test seam: {@code pairKey} stood {@code owner}'s room this session. */
    static void noteOwner(int pairKey, String owner) {
        OWNER_BY_PAIR.put(pairKey, owner);
    }

    public static boolean isEmpty() {
        return STANDING.isEmpty();
    }

    /** The tribute room {@code pos} is inside, or null. */
    @Nullable
    public static Standing at(ResourceKey<Level> dimension, BlockPos pos) {
        if (STANDING.isEmpty()) return null;
        for (Standing s : STANDING.values()) {
            if (s.dimension().equals(dimension) && s.room().isInside(pos)) return s;
        }
        return null;
    }

    /**
     * The tribute room standing straight below {@code pos}, or null: the one whose air {@code pos} is in, past
     * the top of what is saved. Never through the bedrock over the basement (the world above is not the room's),
     * nor inside another pair's room, stood in a lane above this one.
     */
    @Nullable
    public static Standing below(ServerLevel level, BlockPos pos) {
        if (STANDING.isEmpty()) return null;
        int bedrock = PortalTwinSpace.basementOf(level).ceiling();
        Standing nearest = null;
        for (Standing s : STANDING.values()) {
            if (!s.dimension().equals(level.dimension()) || !isOver(s.room(), pos, bedrock)) continue;
            if (nearest == null || s.room().maxY() > nearest.room().maxY()) nearest = s;
        }
        if (nearest == null) return null;
        Integer there = PortalCarriageEvents.portalRoomBodyPairKey(DungeonTrainWorldData.get(level).dims(),
            pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        return there == null || there == nearest.pairKey() ? nearest : null;
    }

    /** Whether {@code pos} is over {@code room}, on the same side of the {@code bedrock} row. Pure. */
    static boolean isOver(BoundingBox room, BlockPos pos, int bedrock) {
        return pos.getY() > room.maxY() && (room.maxY() >= bedrock || pos.getY() < bedrock)
            && pos.getX() >= room.minX() && pos.getX() <= room.maxX()
            && pos.getZ() >= room.minZ() && pos.getZ() <= room.maxZ();
    }

    public static void clear() {
        STANDING.clear();
        OWNER_BY_PAIR.clear();
    }
}
