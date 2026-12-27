package games.brennan.dungeontrain.nap;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.mixin.MinecraftServerStorageAccessor;
import games.brennan.dungeontrain.mixin.PlayerListSaveInvoker;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

/**
 * Writes a woken player's life into the new world before their nap is used up ({@link NapWake#finishLoading}),
 * so a crash before the first autosave still leaves it on disk: in the player file the crash recovery and a
 * reopen read ({@link CrashNapBuilder}, {@link NapBinding}), with the world data the rebuilt nap takes its
 * depth, nap count, narrative and slot from. The singleplayer host's {@code level.dat} is written too, as
 * vanilla loads the host from it. No chunk save (as {@code market/MarketSave}).
 */
public final class NapWakeSave {

    private static final Logger LOGGER = LogUtils.getLogger();

    private NapWakeSave() {}

    /** True once the player's file is on disk, freshly written by this call. Server thread. */
    public static boolean now(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        Path file = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(player.getUUID() + ".dat");
        FileTime before = modified(file);
        try {
            // Vanilla logs and swallows a failed write, so the file itself is checked after.
            ((PlayerListSaveInvoker) server.getPlayerList()).dungeontrain$save(player);
            if (server.isSingleplayerOwner(player.getGameProfile())) {
                ((MinecraftServerStorageAccessor) server).dungeontrain$storageSource().saveDataTag(
                    server.registryAccess(), server.getWorldData(), server.getPlayerList().getSingleplayerData());
            }
            server.overworld().getDataStorage().save();
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Woken player {} could not be saved: {}", player.getName().getString(), e.toString());
            return false;
        }
        return written(before, modified(file));
    }

    /** Whether the player file is there and not the one that was there before the save (if any). */
    static boolean written(FileTime before, FileTime after) {
        return after != null && (before == null || !after.equals(before));
    }

    private static FileTime modified(Path file) {
        try {
            return Files.isRegularFile(file) ? Files.getLastModifiedTime(file) : null;
        } catch (IOException e) {
            return null;
        }
    }
}
