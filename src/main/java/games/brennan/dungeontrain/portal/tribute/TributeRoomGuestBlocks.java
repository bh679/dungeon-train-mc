package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Blocks a visitor placed in somebody else's tribute room on the train. They stand in the room as it is on
 * this train, and are never saved: only what a room's owner places is written to their room
 * ({@link TributeRoomLiveEdits}). A visitor's block comes out again by its placer's hand or the owner's
 * ({@code TributeRoomGuard}).
 *
 * <p>Per standing room (by pair key), as room-local offsets, so they hold across the room being stamped
 * again further down the line. Server memory only: after a restart a visitor's block is part of the room
 * as it stands, like any other, until the room is stood afresh from its owner's save.</p>
 */
public final class TributeRoomGuestBlocks {

    private static final Map<Integer, Map<BlockPos, UUID>> GUESTS = new ConcurrentHashMap<>();

    private TributeRoomGuestBlocks() {}

    private static BlockPos offsetOf(TributeRoomRegistry.Standing standing, BlockPos pos) {
        return pos.subtract(standing.origin());
    }

    /** {@code player} placed blocks at {@code cells} in {@code standing}, which is not theirs. */
    public static void add(TributeRoomRegistry.Standing standing, List<BlockPos> cells, ServerPlayer player) {
        Map<BlockPos, UUID> room = GUESTS.computeIfAbsent(standing.pairKey(), k -> new ConcurrentHashMap<>());
        for (BlockPos pos : cells) room.put(offsetOf(standing, pos), player.getUUID());
    }

    /** Whether the block at {@code pos} is one a visitor placed. */
    public static boolean isGuestBlock(TributeRoomRegistry.Standing standing, BlockPos pos) {
        Map<BlockPos, UUID> room = GUESTS.get(standing.pairKey());
        return room != null && room.containsKey(offsetOf(standing, pos));
    }

    /** Whether the block at {@code pos} is one {@code player} placed as a visitor. */
    public static boolean placedBy(TributeRoomRegistry.Standing standing, BlockPos pos, ServerPlayer player) {
        Map<BlockPos, UUID> room = GUESTS.get(standing.pairKey());
        return room != null && player.getUUID().equals(room.get(offsetOf(standing, pos)));
    }

    /** The block at {@code pos} came out. */
    public static void forget(TributeRoomRegistry.Standing standing, BlockPos pos) {
        Map<BlockPos, UUID> room = GUESTS.get(standing.pairKey());
        if (room != null) room.remove(offsetOf(standing, pos));
    }

    /** The pair's room is erased, or stands as somebody else's: its visitors' blocks went with it. */
    static void onRoomGone(int pairKey) {
        GUESTS.remove(pairKey);
    }

    public static void clear() {
        GUESTS.clear();
    }
}
