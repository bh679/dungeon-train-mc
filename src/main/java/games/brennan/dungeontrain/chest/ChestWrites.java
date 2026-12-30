package games.brennan.dungeontrain.chest;

import games.brennan.dungeontrain.tribute.TributeChests;
import games.brennan.enderchestpersistence.EnderChestStore;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.Supplier;

/**
 * The only way Dungeon Train's own code changes a player's Ender Chest or has it written to disk. Anything
 * that changes it otherwise is put back ({@link ChestGuard}); {@code ChestAccessSourceScanTest} holds every
 * use of the chest to this.
 *
 * <p>What a hopper took out of it on a tribute visit is written to the Tribute Chest first, every time: written
 * without it, the item would be in neither file ({@code ChestWritesFlushTest}).</p>
 */
public final class ChestWrites {

    private ChestWrites() {}

    /** Run {@code action}, which may change {@code player}'s chest. {@code why} names the writer. */
    public static void write(ServerPlayer player, String why, Runnable action) {
        write(player, why, () -> {
            action.run();
            return null;
        });
    }

    /** {@link #write(ServerPlayer, String, Runnable)} with an answer. Inside another write it is part of that one. */
    public static <T> T write(ServerPlayer player, String why, Supplier<T> action) {
        boolean mine = ChestGuard.begin(player, why);
        try {
            return action.get();
        } finally {
            if (mine) ChestGuard.end(player);
        }
    }

    /** Run {@code swap}, which may put another slot's chest in the live one's place and write both. */
    public static void swap(ServerPlayer player, Runnable swap) {
        TributeChests.flush(player.getUUID());
        ChestFileRecord.ahead(player);
        write(player, "swap", swap);
        ChestGuard.rebase(player, player.gameMode.getGameModeForPlayer());
        ChestFileRecord.written(player.getUUID());
    }

    /** {@code player}'s chest has been loaded and settled after login. */
    public static void joined(ServerPlayer player) {
        ChestGuard.rebase(player, player.gameMode.getGameModeForPlayer());
        ChestFileRecord.seal(player.getUUID());
    }

    /** Write the live chest to disk as it stands now (nothing when it already is). */
    public static void checkpoint(ServerPlayer player) {
        TributeChests.flush(player.getUUID());
        ChestFileRecord.ahead(player);
        EnderChestStore.checkpoint(player);
    }

    /** EnderChestPersistence is about to write the live chest itself. */
    public static void aboutToSave(ServerPlayer player) {
        TributeChests.flush(player.getUUID());
        ChestFileRecord.ahead(player);
    }
}
