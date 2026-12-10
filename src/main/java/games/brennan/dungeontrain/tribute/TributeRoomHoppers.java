package games.brennan.dungeontrain.tribute;

import games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.function.Predicate;

/**
 * Hoppers work in a tribute room only while its owner is dead: on a death visit, where
 * {@link TributeHopperCapabilities} moves their Ender Chest into their Tribute Chest. A room standing on the
 * live train ({@link TributeRoomRegistry}) is look-only, so a hopper there does nothing, and neither does a
 * hopper just outside one that would pull from or push into it. Asked by {@code mixin.HopperTributeRoomMixin}
 * before every hopper move; the items stay where they are.
 */
public final class TributeRoomHoppers {

    private TributeRoomHoppers() {}

    /** Whether the hopper at {@code pos}, facing {@code facing}, is stopped. One map check when no room stands. */
    public static boolean frozen(Level level, BlockPos pos, Direction facing) {
        if (TributeRoomRegistry.isEmpty() || !(level instanceof ServerLevel server)) return false;
        return frozen(p -> TributeRoomRegistry.at(server.dimension(), p) != null, pos, facing);
    }

    /** Pure: the hopper, what it pulls from (above) or what it pushes into (its facing) is in a live room. */
    static boolean frozen(Predicate<BlockPos> inLiveRoom, BlockPos pos, Direction facing) {
        return inLiveRoom.test(pos) || inLiveRoom.test(pos.above()) || inLiveRoom.test(pos.relative(facing));
    }
}
