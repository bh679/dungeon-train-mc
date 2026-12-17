package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Collection;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Saves the players right before a drifting build is read for an upload, so the world on disk is never
 * behind the relay's copy. Server thread only.
 *
 * <p>One save covers every upload of a tick: players act between ticks, not during one.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class SaveBeforeUpload {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** A save at least this long logs at INFO. */
    private static final long SLOW_MS = 100L;

    private static boolean inTick;
    private static boolean flushing;
    private static boolean flushQueued;
    /** How this tick's save went; null before it. */
    private static Boolean result;

    private SaveBeforeUpload() {}

    /** True once every player online is saved as they are now. False: do not upload. */
    static boolean ensure(ServerLevel level) {
        MinecraftServer server = level.getServer();
        return once(!server.isRunning(), () -> save(server));
    }

    /** {@link #ensure} for the flusher, which sends everything waiting with it: no build has to be told. */
    static boolean ensureForFlush(ServerLevel level) {
        flushing = true;
        try {
            return ensure(level);
        } finally {
            flushing = false;
        }
    }

    /** {@code save}, at most once a tick (or once for a server that is stopping). */
    static boolean once(boolean stopping, BooleanSupplier save) {
        if (result != null && (inTick || stopping)) return result;
        result = save.getAsBoolean();
        return result;
    }

    static void reset(boolean tickRunning) {
        inTick = tickRunning;
        result = null;
    }

    private static boolean save(MinecraftServer server) {
        long start = System.nanoTime();
        boolean ok = all(server.getPlayerList().getPlayers(), SaveBeforeUpload::save);
        long ms = (System.nanoTime() - start) / 1_000_000L;
        if (!ok) LOGGER.warn("[DungeonTrain] drifting upload held: a player could not be saved.");
        else if (ms >= SLOW_MS) LOGGER.info("[DungeonTrain] saved the players for a drifting upload in {} ms", ms);
        else LOGGER.debug("[DungeonTrain] saved the players for a drifting upload in {} ms", ms);
        return ok;
    }

    private static boolean save(ServerPlayer player) {
        Path file = player.server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(player.getUUID() + ".dat");
        Path level = player.server.getWorldPath(LevelResource.LEVEL_DATA_FILE);
        FileTime fileBefore = modified(file), levelBefore = modified(level);
        // The game logs and swallows a failed write, so the files themselves are checked after. A
        // singleplayer owner is read back from level.dat.
        return MarketSave.now(player) && written(fileBefore, modified(file))
            && (!player.server.isSingleplayerOwner(player.getGameProfile()) || written(levelBefore, modified(level)));
    }

    /** Saves every one, also after one failed. */
    static <T> boolean all(Collection<T> players, Predicate<T> save) {
        boolean ok = true;
        for (T player : players) ok &= save.test(player);
        return ok;
    }

    static boolean written(FileTime before, FileTime after) {
        return after != null && !after.equals(before);
    }

    private static FileTime modified(Path file) {
        try {
            return Files.isRegularFile(file) ? Files.getLastModifiedTime(file) : null;
        } catch (IOException e) {
            return null;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTickStart(ServerTickEvent.Pre event) {
        reset(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTickEnd(ServerTickEvent.Post event) {
        reset(false);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        reset(false);
        flushQueued = false;
    }

    /**
     * A player is on disk with whatever they took, so every build here has to tell the relay too: once the
     * save under way is finished, and without waiting for a tick, as a paused game has none.
     */
    @SubscribeEvent
    public static void onPlayerSave(PlayerEvent.SaveToFile event) {
        if (flushing || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (SharedCarriageRegistry.all().isEmpty() && SharedRoomRegistry.isEmpty()) return;
        for (SharedCarriageRegistry.Instance inst : SharedCarriageRegistry.all()) inst.timing().playerSaved();
        for (SharedRoomRegistry.Instance inst : SharedRoomRegistry.all()) inst.timing().playerSaved();
        if (flushQueued) return;
        flushQueued = true;
        MinecraftServer server = player.server;
        server.tell(new TickTask(server.getTickCount(), () -> {
            flushQueued = false;
            SharedCarriageEvents.flushNow(server);
        }));
    }
}
