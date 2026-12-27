package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.mixin.MinecraftServerStorageAccessor;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
import games.brennan.dungeontrain.world.OwnerSave;
import games.brennan.dungeontrain.world.WorldStorageSave;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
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
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Saves the players right before a drifting build is read for an upload, so the world on disk is never
 * behind the relay's copy. Server thread only.
 *
 * <p>One save covers every upload of a tick: players act between ticks, not during one. A player whose last
 * save already holds what they carry now is left alone ({@link SavedPlayers}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class SaveBeforeUpload {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** A save at least this long logs at INFO. */
    private static final long SLOW_MS = 100L;

    private static final long PAUSED_RETRY_MS = 1_000L;

    /** The running server's. A new one takes its place when that server has stopped. */
    private static State state = new State();

    /** The running server's saved players, for tests. */
    static SavedPlayers players() {
        return state.players;
    }

    private SaveBeforeUpload() {}

    /** Everything kept while one server runs. */
    static final class State {
        final SavedPlayers players = new SavedPlayers();
        private boolean inTick;
        /** How this tick's save went; null before it. */
        private Boolean result;
        /** The save under way is ours, so its outcome is asked for even with no build left standing. */
        private boolean saving;
        /** The save under way is the flusher's, which sends everything waiting with it. */
        private boolean flushing;
        private boolean flushQueued;
        /** The next flush of a paused game; null when none is due. */
        private CompletableFuture<Void> retry;

        /** {@code save}, at most once a tick (or once for a server that is stopping). */
        boolean once(boolean stopping, BooleanSupplier save) {
            if (result != null && (inTick || stopping)) return result;
            result = save.getAsBoolean();
            return result;
        }

        void tick(boolean running) {
            inTick = running;
            result = null;
        }

        /** Run {@code flush} after {@code delayMs}, on a thread of its own. Takes the place of one still waiting. */
        void retryAfter(long delayMs, Runnable flush) {
            cancelRetry();
            retry = new CompletableFuture<Void>().completeOnTimeout(null, delayMs, TimeUnit.MILLISECONDS);
            retry.thenRun(flush);
        }

        /** Nothing waiting may hold on to the server. */
        void cancelRetry() {
            if (retry != null) retry.cancel(false);
            retry = null;
        }
    }

    /** True once every player online is on disk with the items they hold now. False: do not upload. */
    static boolean ensure(ServerLevel level) {
        MinecraftServer server = level.getServer();
        return state.once(!server.isRunning(), () -> save(server));
    }

    /** {@link #ensure} for the flusher, which sends everything waiting with it: no build has to be told. */
    static boolean ensureForFlush(ServerLevel level) {
        state.flushing = true;
        try {
            return ensure(level);
        } finally {
            state.flushing = false;
        }
    }

    private static boolean save(MinecraftServer server) {
        long start = System.nanoTime();
        List<ServerPlayer> online = server.getPlayerList().getPlayers();
        int[] written = new int[1];
        // The world's own chests first, also with nobody to save: an item in a build may have come out of one.
        boolean ok = WorldStorageSave.now(server) && all(online, player -> {
            if (state.players.isCurrent(player)) return true;
            written[0]++;
            return save(player);
        });
        // The owner reads their own level.dat back, and is logged out before a closing world stops.
        if (server.isSingleplayer() && online.stream().noneMatch(OwnerSave::isOwner)) {
            ok &= writesLevel(server, () -> ((MinecraftServerStorageAccessor) server).dungeontrain$storageSource()
                .saveDataTag(server.registryAccess(), server.getWorldData(), server.getPlayerList().getSingleplayerData()));
        }
        long us = (System.nanoTime() - start) / 1_000L, ms = us / 1_000L;
        if (!ok) LOGGER.warn("[DungeonTrain] drifting upload held: a player could not be saved.");
        else if (ms >= SLOW_MS) LOGGER.info("[DungeonTrain] saved the players for a drifting upload in {} ms ({} of {})", ms, written[0], online.size());
        else LOGGER.debug("[DungeonTrain] saved the players for a drifting upload in {} us ({} of {})", us, written[0], online.size());
        return ok;
    }

    private static boolean save(ServerPlayer player) {
        // The game logs and swallows a failed write, but tells only of one that worked.
        state.players.forget(player);
        boolean[] saved = new boolean[1];
        Runnable write = () -> saved[0] = MarketSave.now(player);
        boolean level = true;
        state.saving = true;
        try {
            if (OwnerSave.isOwner(player)) level = writesLevel(player.server, write);
            else write.run();
        } finally {
            state.saving = false;
        }
        if (saved[0] && level && state.players.isKnown(player)) return true;
        state.players.forget(player);
        return false;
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

    public static boolean written(FileState before, FileState after) {
        return after != null && !after.equals(before);
    }

    /** What tells one write of a file from the next. The time alone is too coarse on some disks. */
    public record FileState(FileTime modified, Object key, long size) {
        public static FileState of(Path file) {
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
        state.tick(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTickEnd(ServerTickEvent.Post event) {
        state.tick(false);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        state.cancelRetry();
        state = new State();
    }

    /**
     * The player is gone, or their old body after a death. Not at logout: the game saves them once more after
     * that event, and only then takes them out of the level. A change of dimension comes by here too, and
     * costs one save.
     */
    @SubscribeEvent
    public static void onLeaveLevel(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) state.players.forget(player);
    }

    /** What a chest screen moved may be in a file that is written with the player: save them again. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScreenOpened(PlayerContainerEvent.Open event) {
        screenUsed(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScreenClosed(PlayerContainerEvent.Close event) {
        screenUsed(event);
    }

    private static void screenUsed(PlayerContainerEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getContainer() != player.inventoryMenu) {
            state.players.forget(player);
        }
    }

    /**
     * A player is on disk with whatever they took, so every build here has to tell the relay too: once the
     * save under way is finished, and without waiting for a tick, as a paused game has none.
     *
     * <p>HIGHEST: what is remembered as saved is the player as written, before other listeners change them.</p>
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPlayerSave(PlayerEvent.SaveToFile event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        boolean builds = !SharedCarriageRegistry.all().isEmpty() || !SharedRoomRegistry.isEmpty();
        if (builds || state.saving) state.players.saved(player);
        else state.players.forget(player);
        if (state.flushing || !builds) return;
        for (SharedCarriageRegistry.Instance inst : SharedCarriageRegistry.all()) inst.timing().playerSaved();
        for (SharedRoomRegistry.Instance inst : SharedRoomRegistry.all()) inst.timing().playerSaved();
        if (state.flushQueued) return;
        state.flushQueued = true;
        MinecraftServer server = player.server;
        server.tell(new TickTask(server.getTickCount(), () -> {
            state.flushQueued = false;
            flushNow(server);
        }));
    }

    /** A flush now, and again while the game is paused with something still to send: no tick will do it. */
    private static void flushNow(MinecraftServer server) {
        SharedCarriageEvents.flushNow(server);
        if (!server.isRunning() || !server.isPaused() || !anyWaiting()) return;
        state.retryAfter(PAUSED_RETRY_MS, () -> server.tell(new TickTask(server.getTickCount(), () -> {
            if (server.isPaused()) flushNow(server);
        })));
    }

    private static boolean anyWaiting() {
        return Stream.concat(SharedCarriageRegistry.all().stream(), SharedRoomRegistry.all().stream())
            .anyMatch(build -> !build.isCulled() && !build.isDetached()
                && (build.hasPending() || build.isCallInFlight() || build.timing().isSaved()));
    }
}
