package games.brennan.dungeontrain.world;

import games.brennan.dungeontrain.event.SaveBeforeUpload;
import games.brennan.dungeontrain.event.SaveBeforeUpload.FileState;
import games.brennan.dungeontrain.mixin.MinecraftServerStorageAccessor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.function.BooleanSupplier;

/**
 * Keeps files that outlive the world in step with the inventory saved inside it.
 *
 * <p>A singleplayer owner is read back from {@code level.dat}, which a save writes only after every chunk,
 * so their own player file being on disk is not enough. Server thread only.</p>
 *
 * <p><b>One write per player save.</b> A single save of the owner can ask for {@code level.dat} up to three
 * times (their Ender Chest, their Dungeon Chest, then {@code market/MarketSave} itself), each a full synced
 * write that froze slow disks for a second or more apiece (player logs of 16 to 24 Dec 2026). The owner's
 * data in {@code level.dat} is the tag the integrated server took as it saved them, a new one each save, so
 * while that same tag is the one this class last put on disk the file already holds it and a repeat would
 * write the same player again ({@link WrittenOnce}).</p>
 */
public final class OwnerSave {

    /** The owner's save that {@code level.dat} was last seen to take from this class. */
    private static final WrittenOnce<CompoundTag> LEVEL_DATA = new WrittenOnce<>();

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
        return levelData(server);
    }

    /**
     * Put the owner, as they were last saved, in {@code level.dat}, on disk before this returns. Nothing is
     * written when this class already put that very save there. False when it did not get there.
     */
    public static boolean levelData(MinecraftServer server) {
        CompoundTag owner = server.getPlayerList().getSingleplayerData();
        return LEVEL_DATA.write(owner, () -> writeLevelData(server, owner));
    }

    private static WrittenOnce.Result writeLevelData(MinecraftServer server, CompoundTag owner) {
        Path file = server.getWorldPath(LevelResource.LEVEL_DATA_FILE);
        FileState before = FileState.of(file);
        ((MinecraftServerStorageAccessor) server).dungeontrain$storageSource().saveDataTag(
            server.registryAccess(), server.getWorldData(), owner);
        // The periodic autosave hands that write to a background thread: wait for it.
        if (!LevelDataWriter.shared().drain()) return WrittenOnce.Result.FAILED;
        // The game logs and swallows a failed write, so only a file seen to change counts as holding this save.
        return SaveBeforeUpload.written(before, FileState.of(file)) ? WrittenOnce.Result.SEEN : WrittenOnce.Result.UNSEEN;
    }

    /** Each step only once the one before it is on disk. Pure ordering seam. */
    public static boolean inOrder(BooleanSupplier removals, BooleanSupplier inventory, BooleanSupplier chest) {
        return removals.getAsBoolean() && inventory.getAsBoolean() && chest.getAsBoolean();
    }
}
