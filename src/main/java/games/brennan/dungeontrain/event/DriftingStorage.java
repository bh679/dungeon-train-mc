package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.block.engine.EngineFuelTracker;
import games.brennan.dungeontrain.train.SharedCarriageLookup;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
import games.brennan.dungeontrain.trainperks.builder.BonusBlocksChest;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Whether what is in a chest travels with a drifting carriage or a drifting dimensional room. Read only. */
public final class DriftingStorage {

    private DriftingStorage() {}

    /** Whether the block at {@code pos} is part of a drifting build, so what is in it came, or goes, from world to world. */
    public static boolean isDrifting(ServerLevel level, BlockPos pos) {
        // A Bonus Blocks chest never travels with the build.
        if (BonusBlocksChest.isBonusChest(level.getBlockEntity(pos))) return false;
        SharedCarriageRegistry.Instance carriage = SharedCarriageLookup.byBlockPos(level, pos);
        if (carriage != null) return !carriage.isCulled();
        SharedRoomRegistry.Instance room = room(level, pos);
        return room != null && !room.isCulled();
    }

    /** Whether something {@code player} leaves at {@code pos} will reach another world: the build is shared, and not out of fuel. */
    public static boolean travelsOn(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!SharedCarriageGate.sendsBack() || !SharedCarriageGate.canContribute(player) || !isDrifting(level, pos)) return false;
        SharedCarriageRegistry.Instance carriage = SharedCarriageLookup.byBlockPos(level, pos);
        if (carriage != null) return SharedCarriageAdvancementEvents.isFuelled(EngineFuelTracker.fuelOf(level, carriage));
        SharedRoomRegistry.Instance room = room(level, pos);
        // A room goes nowhere until it is on the relay or somebody has built in it.
        return room != null && (room.isOnRelay() || room.isBlockEditedThisSession());
    }

    private static SharedRoomRegistry.Instance room(ServerLevel level, BlockPos pos) {
        return SharedRoomRegistry.isEmpty() ? null : SharedRoomRegistry.byWorldPos(level, pos);
    }
}
