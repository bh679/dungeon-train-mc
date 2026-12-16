package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.mixin.MinecraftServerStorageAccessor;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.portal.tribute.TributeVisitCheckpoints;
import games.brennan.dungeontrain.world.LevelDataWriter;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * Writes a player's Dungeon Chest and their inventory to disk as one step. The chest's file outlives the
 * world the inventory is saved in, so the two are never left to separate saves.
 *
 * <p>The order is the same everywhere ({@link #inOrder}): what left the chest leaves its file, then the
 * inventory is saved, then the chest is written whole. Anything else that stores what the player carries
 * (a nap, a tribute visit's record) goes through here first. Server thread only.</p>
 */
public final class DungeonChestCommit {

    private DungeonChestCommit() {}

    /**
     * Save {@code player} and their Dungeon Chest now, an open one included. False when either did not reach
     * disk; the chest then waits for the next save.
     */
    public static boolean now(ServerPlayer player) {
        stageOpen(player);
        DungeonChestStore store = DungeonChestStore.DEFAULT;
        UUID id = player.getUUID();
        // The player save below runs onPlayerSave, which writes the whole chest. Still staged: it did not.
        return inOrder(() -> removals(player),
            () -> MarketSave.now(player), () -> !store.hasStaged(id));
    }

    /** {@code menu} closed: save it with the player. After the logout save, only the chest is left to write. */
    static void closed(ServerPlayer player, DungeonChestMenu menu) {
        menu.stageChanges(player, false);
        if (!DungeonChestStore.DEFAULT.hasStaged(player.getUUID())) return;
        if (player.hasDisconnected()) DungeonChestStore.DEFAULT.flush(player.getUUID());
        else now(player);
    }

    /**
     * {@code player}'s file was just written. A singleplayer owner is read back from {@code level.dat}, which
     * the game writes only after every chunk, so with a changed chest it is written here.
     */
    static void onPlayerSave(ServerPlayer player) {
        stageOpen(player);
        DungeonChestStore store = DungeonChestStore.DEFAULT;
        UUID id = player.getUUID();
        if (!store.hasStaged(id)) return;
        inOrder(() -> removals(player), () -> saveOwner(player), () -> store.flush(id));
    }

    /** Stage the Dungeon Chest {@code player} has open, if any, as it stands. */
    public static void stageOpen(ServerPlayer player) {
        if (player.containerMenu instanceof DungeonChestMenu menu) {
            // A visit's record keeps the cursor itself.
            menu.stageChanges(player, !TributeRoomVisitSessions.isVisiting(player.getUUID()));
        }
    }

    /**
     * On a visit its record goes first instead, as it knows both states of the chest; without it the chest
     * waits. (A no-op when the record already stands as things are.)
     */
    private static boolean removals(ServerPlayer player) {
        return TributeRoomVisitSessions.isVisiting(player.getUUID())
            ? TributeVisitCheckpoints.write(player, "dungeon chest")
            : DungeonChestStore.DEFAULT.flushRemovals(player.getUUID(), player.registryAccess());
    }

    /** Each step only once the one before it is on disk. Pure ordering seam. */
    static boolean inOrder(BooleanSupplier removals, BooleanSupplier inventory, BooleanSupplier chest) {
        return removals.getAsBoolean() && inventory.getAsBoolean() && chest.getAsBoolean();
    }

    private static boolean saveOwner(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null || !server.isSingleplayerOwner(player.getGameProfile())) return true;
        ((MinecraftServerStorageAccessor) server).dungeontrain$storageSource().saveDataTag(
            server.registryAccess(), server.getWorldData(), server.getPlayerList().getSingleplayerData());
        // The periodic autosave hands that write to a background thread: the chest waits for it.
        return LevelDataWriter.shared().drain();
    }
}
