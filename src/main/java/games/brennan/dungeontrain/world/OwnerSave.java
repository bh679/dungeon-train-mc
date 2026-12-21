package games.brennan.dungeontrain.world;

import games.brennan.dungeontrain.mixin.MinecraftServerStorageAccessor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.function.BooleanSupplier;

/**
 * Keeps files that outlive the world in step with the inventory saved inside it.
 *
 * <p>A singleplayer owner is read back from {@code level.dat}, which a save writes only after every chunk,
 * so their own player file being on disk is not enough. Server thread only.</p>
 */
public final class OwnerSave {

    private OwnerSave() {}

    /** Whether {@code player} is the one {@code level.dat} holds. */
    public static boolean isOwner(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        return server != null && server.isSingleplayerOwner(player.getGameProfile());
    }

    /**
     * {@code player}'s file was just written: put the same state in {@code level.dat}, on disk before this
     * returns. Nothing to do for anyone but the owner. False when it did not get there.
     */
    public static boolean write(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        // Here too: the autosave writes players before chunks.
        if (server != null && !WorldStorageSave.now(server)) return false;
        if (!isOwner(player)) return true;
        ((MinecraftServerStorageAccessor) server).dungeontrain$storageSource().saveDataTag(
            server.registryAccess(), server.getWorldData(), server.getPlayerList().getSingleplayerData());
        // The periodic autosave hands that write to a background thread: wait for it.
        return LevelDataWriter.shared().drain();
    }

    /** Each step only once the one before it is on disk. Pure ordering seam. */
    public static boolean inOrder(BooleanSupplier removals, BooleanSupplier inventory, BooleanSupplier chest) {
        return removals.getAsBoolean() && inventory.getAsBoolean() && chest.getAsBoolean();
    }
}
