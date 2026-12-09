package games.brennan.dungeontrain.editor;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.EditorUnsavedListPacket;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Answers the menu's "what is unsaved?" request without making the server thread wait on disk.
 *
 * <p>{@link EditorDirtyCheck#findDirty} compares every stamped plot's blocks with its snapshot.
 * Plots the author has walked away from are unloaded, and reading a block there loads the chunk
 * synchronously: player logs of 2026-12-09 show the server thread stopped for 2 to 4.8 s in
 * exactly that read. Treating an unloaded plot as clean is not an option. The request is made on
 * demand, so there is no earlier verdict to fall back on, and the answer gates a category switch
 * that wipes every plot.</p>
 *
 * <p>So the chunks are loaded first, through tickets, and the scan runs on the tick they are all
 * in. Requests that arrive meanwhile share that one scan. If the chunks have not arrived after
 * {@link EditorDirtyScanWait#TIMEOUT_TICKS} the scan runs regardless, as it always did, so a slow
 * disk costs a stall but never a wrong answer.</p>
 *
 * <p>Only this packet path is deferred. Commands and guards that need the list inline still call
 * {@code findDirty} directly.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class EditorDirtyScanQueue {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Twice the wait, so a ticket this class failed to take back still expires by itself. */
    private static final int TICKET_LIFETIME = EditorDirtyScanWait.TIMEOUT_TICKS * 2;

    /** Radius 0: the chunk reaches FULL, which is all a block read needs. Nothing starts ticking. */
    private static final TicketType<ChunkPos> TICKET = TicketType.create(
        "dungeontrain_editor_dirty_scan", Comparator.comparingLong(ChunkPos::toLong), TICKET_LIFETIME);

    /** Server thread only: the packet handler is enqueued onto it, and the tick event fires on it. */
    private static final EditorDirtyScanWait WAIT = new EditorDirtyScanWait();

    private EditorDirtyScanQueue() {}

    /** Send {@code player} the unsaved list: now if nothing has to load, else when it has. */
    public static void request(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        ServerLevel overworld = server.overworld();
        if (WAIT.isWaiting()) {
            WAIT.join(player.getUUID());
            return;
        }
        Set<Long> missing = missingChunks(overworld);
        if (missing.isEmpty()) {
            reply(overworld, List.of(player));
            return;
        }
        placeTickets(overworld, WAIT.ticket(missing));
        WAIT.join(player.getUUID());
        LOGGER.info("[DungeonTrain] Editor unsaved scan: loading {} plot chunks before scanning", missing.size());
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!WAIT.isWaiting()) return;
        MinecraftServer server = event.getServer();
        ServerLevel overworld = server.overworld();
        Set<Long> missing = missingChunks(overworld);
        EditorDirtyScanWait.Step step = WAIT.tick(missing.isEmpty());
        if (step == EditorDirtyScanWait.Step.WAIT) {
            // A plot stamped while we wait brings chunks nobody has asked for yet.
            placeTickets(overworld, WAIT.ticket(missing));
            return;
        }
        if (step == EditorDirtyScanWait.Step.SCAN_TIMED_OUT) {
            LOGGER.warn("[DungeonTrain] Editor unsaved scan: {} of {} plot chunks still not loaded after {} ticks, scanning anyway",
                missing.size(), WAIT.ticketed().size(), WAIT.waitedTicks());
        }
        // Whoever logged out while waiting has no menu left to answer.
        List<ServerPlayer> online = new ArrayList<>();
        for (UUID id : WAIT.waiters()) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) online.add(p);
        }
        try {
            long unsaved = online.isEmpty() ? 0 : reply(overworld, online);
            LOGGER.info("[DungeonTrain] Editor unsaved scan: answered {} player(s) with {} unsaved after waiting {} ticks for {} chunks",
                online.size(), unsaved, WAIT.waitedTicks(), WAIT.ticketed().size());
        } finally {
            releaseTickets(overworld, WAIT.ticketed());
            WAIT.reset();
        }
    }

    /** The integrated server can stop mid-wait; the next world must not inherit its waiters. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        WAIT.reset();
    }

    /** Scan and send; answers how many rows read as unsaved (not merely unpromoted), for the log. */
    private static long reply(ServerLevel overworld, List<ServerPlayer> players) {
        CarriageDims dims = DungeonTrainWorldData.get(overworld).dims();
        List<EditorDirtyCheck.DirtyEntry> rows = EditorDirtyCheck.findDirty(overworld, dims);
        EditorUnsavedListPacket packet = new EditorUnsavedListPacket(rows);
        for (ServerPlayer player : players) DungeonTrainNet.sendTo(player, packet);
        return rows.stream().filter(EditorDirtyCheck.DirtyEntry::isUnsaved).count();
    }

    /** Snapshot-plot chunks the scan would have to load: {@code findDirty} reads the overworld only. */
    private static Set<Long> missingChunks(ServerLevel overworld) {
        Set<Long> missing = new LinkedHashSet<>();
        for (Long chunk : EditorPlotSnapshots.snapshotChunks(overworld.dimension())) {
            if (overworld.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk)) == null) {
                missing.add(chunk);
            }
        }
        return missing;
    }

    private static void placeTickets(ServerLevel level, Set<Long> chunks) {
        for (Long chunk : chunks) {
            ChunkPos pos = new ChunkPos(chunk);
            level.getChunkSource().addRegionTicket(TICKET, pos, 0, pos);
        }
    }

    private static void releaseTickets(ServerLevel level, Set<Long> chunks) {
        for (Long chunk : chunks) {
            ChunkPos pos = new ChunkPos(chunk);
            level.getChunkSource().removeRegionTicket(TICKET, pos, 0, pos);
        }
    }
}
