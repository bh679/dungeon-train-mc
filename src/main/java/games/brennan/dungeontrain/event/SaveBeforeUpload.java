package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.mixin.MinecraftServerStorageAccessor;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
import games.brennan.dungeontrain.world.OwnerSave;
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
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Collection;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Stream;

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

    private static final long PAUSED_RETRY_MS = 1_000L;

    /** The player the game last reported written to disk. */
    private static UUID lastSaved;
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
        // The owner reads their own level.dat back, and is logged out before a closing world stops.
        if (server.isSingleplayer() && server.getPlayerList().getPlayers().stream().noneMatch(OwnerSave::isOwner)) {
            ok &= writesLevel(server, () -> ((MinecraftServerStorageAccessor) server).dungeontrain$storageSource()
                .saveDataTag(server.registryAccess(), server.getWorldData(), server.getPlayerList().getSingleplayerData()));
        }
        long ms = (System.nanoTime() - start) / 1_000_000L;
        if (!ok) LOGGER.warn("[DungeonTrain] drifting upload held: a player could not be saved.");
        else if (ms >= SLOW_MS) LOGGER.info("[DungeonTrain] saved the players for a drifting upload in {} ms", ms);
        else LOGGER.debug("[DungeonTrain] saved the players for a drifting upload in {} ms", ms);
        return ok;
    }

    private static boolean save(ServerPlayer player) {
        // The game logs and swallows a failed write, but tells only of one that worked.
        lastSaved = null;
        boolean[] saved = new boolean[1];
        Runnable write = () -> saved[0] = MarketSave.now(player);
        boolean level = true;
        if (OwnerSave.isOwner(player)) level = writesLevel(player.server, write);
        else write.run();
        return saved[0] && player.getUUID().equals(lastSaved) && level;
    }

    /** Whether {@code write} put a new {@code level.dat} on disk. */
    private static boolean writesLevel(MinecraftServer server, Runnable write) {
        Path level = server.getWorldPath(LevelResource.LEVEL_DATA_FILE);
        FileState before = FileState.of(level);
        write.run();
        return written(before, FileState.of(level));
    }

    /** Saves every one, also after one failed. */
    static <T> boolean all(Collection<T> players, Predicate<T> save) {
        boolean ok = true;
        for (T player : players) ok &= save.test(player);
        return ok;
    }

    static boolean written(FileState before, FileState after) {
        return after != null && !after.equals(before);
    }

    /** What tells one write of a file from the next. The time alone is too coarse on some disks. */
    record FileState(FileTime modified, Object key, long size) {
        static FileState of(Path file) {
            try {
                BasicFileAttributes a = Files.readAttributes(file, BasicFileAttributes.class);
                return new FileState(a.lastModifiedTime(), a.fileKey(), a.size());
            } catch (IOException e) {
                return null;
            }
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
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        lastSaved = player.getUUID();
        if (flushing) return;
        if (SharedCarriageRegistry.all().isEmpty() && SharedRoomRegistry.isEmpty()) return;
        for (SharedCarriageRegistry.Instance inst : SharedCarriageRegistry.all()) inst.timing().playerSaved();
        for (SharedRoomRegistry.Instance inst : SharedRoomRegistry.all()) inst.timing().playerSaved();
        if (flushQueued) return;
        flushQueued = true;
        MinecraftServer server = player.server;
        server.tell(new TickTask(server.getTickCount(), () -> {
            flushQueued = false;
            flushNow(server);
        }));
    }

    /** A flush now, and again while the game is paused with something still to send: no tick will do it. */
    private static void flushNow(MinecraftServer server) {
        SharedCarriageEvents.flushNow(server);
        if (!server.isPaused() || !anyWaiting()) return;
        CompletableFuture.delayedExecutor(PAUSED_RETRY_MS, TimeUnit.MILLISECONDS).execute(() ->
            server.tell(new TickTask(server.getTickCount(), () -> {
                if (server.isPaused()) flushNow(server);
            })));
    }

    private static boolean anyWaiting() {
        return Stream.concat(SharedCarriageRegistry.all().stream(), SharedRoomRegistry.all().stream())
            .anyMatch(build -> !build.isCulled() && !build.isDetached()
                && (build.hasPending() || build.isCallInFlight() || build.timing().isSaved()));
    }
}
