package games.brennan.dungeontrain.portal;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.mixin.EntitySectionManagerInvoker;
import games.brennan.dungeontrain.mixin.ServerLevelEntityManagerAccessor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.slf4j.Logger;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Waits for the entities of chunks that have only just been loaded.
 *
 * <p>Loading a chunk brings its blocks at once and its entities a moment later, off a file of their own.
 * A room read in between looks empty: its save would hold no mobs or armor stands, and the originals
 * would then turn up in whatever is built there next.</p>
 */
final class RoomEntityLoad {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** One small file read per chunk; past this something is wrong and the room is read as it is. */
    private static final long MAX_WAIT_NANOS = TimeUnit.SECONDS.toNanos(2);

    private RoomEntityLoad() {}

    /** Server thread only. Returns at once when every entity is in, which is nearly always. */
    static void await(ServerLevel level, List<ChunkPos> chunks, String what) {
        if (allIn(level, chunks)) return;
        EntitySectionManagerInvoker manager =
            (EntitySectionManagerInvoker) ((ServerLevelEntityManagerAccessor) level).dungeontrain$entityManager();
        long started = System.nanoTime();
        // As a task of the server's own: outside one it stops running queued work once the tick has used
        // up its time, and the entities being waited for arrive as queued work.
        MinecraftServer server = level.getServer();
        server.doRunTask(new TickTask(server.getTickCount(), () -> server.managedBlock(() -> {
            manager.dungeontrain$processPendingLoads();
            return allIn(level, chunks) || System.nanoTime() - started > MAX_WAIT_NANOS;
        })));
        String took = PortalRoomMemory.ms(System.nanoTime() - started);
        if (allIn(level, chunks)) {
            LOGGER.info("[DungeonTrain] Waited {} ms for the entities of {}", took, what);
        } else {
            LOGGER.warn("[DungeonTrain] The entities of {} were not in after {} ms; it is read without them", what, took);
        }
    }

    private static boolean allIn(ServerLevel level, List<ChunkPos> chunks) {
        return chunks.stream().allMatch(chunk -> level.areEntitiesLoaded(chunk.toLong()));
    }
}
