package games.brennan.dungeontrain.track;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The parts of stairs platforms that land beyond their stairs' write window, waiting for their chunk.
 *
 * <p>A platform may be up to {@code TrackKind.STAIRS_PLATFORM_MAX} — 32 blocks out and along — but a
 * worldgen feature can write only one chunk either side of the chunk it decorates. The stairs' chunk
 * stamps everything inside that window ({@link StairsPlatformStamp#stampFromStairsChunk}) and files
 * the rest here, one entry per chunk it still covers. When that chunk is loaded, whether it generated
 * before the stairs or after, the server thread stamps the platform clipped to its columns, and the
 * entry is spent. Either order ends with the same blocks.</p>
 *
 * <p>It waits for the chunk's eight neighbours too. The stamp writes on the live level, and each write
 * shape-updates and reads the blocks beside it, one block past the chunk's edge. An owed chunk usually
 * loads at the edge of what is loaded, so stamping it alone made the server thread generate the
 * neighbours on the spot: seconds-long ticks on a ride. With all nine loaded, nothing it touches can.</p>
 *
 * <p>Per level, saved, so a platform waiting on an unvisited chunk survives a restart.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class StairsPlatformPending extends SavedData {

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String NAME = "dungeontrain_stairs_platform_pending";

    /** Everything a platform stamp needs, so the chunk can stamp it with no other context. */
    public record Job(String name, int centerX, int stairsCentreZ, int deckY, boolean flipped, boolean carve,
                      int corridorMinZ, int corridorMaxZ) {

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("name", name);
            t.putInt("x", centerX);
            t.putInt("z", stairsCentreZ);
            t.putInt("y", deckY);
            t.putBoolean("flipped", flipped);
            t.putBoolean("carve", carve);
            t.putInt("cMin", corridorMinZ);
            t.putInt("cMax", corridorMaxZ);
            return t;
        }

        static Job load(CompoundTag t) {
            return new Job(t.getString("name"), t.getInt("x"), t.getInt("z"), t.getInt("y"),
                t.getBoolean("flipped"), t.getBoolean("carve"), t.getInt("cMin"), t.getInt("cMax"));
        }
    }

    /** Chunk ({@link ChunkPos#toLong}) → platforms still owed to it. */
    private final Map<Long, List<Job>> byChunk = new HashMap<>();

    /**
     * Chunks to look at each server tick, per level: just loaded, just filed, or waiting for neighbours.
     * Value = game time the tick first saw the key ({@link #UNSEEN} until then).
     */
    private static final Map<ResourceKey<Level>, Map<Long, Long>> TO_CHECK = new ConcurrentHashMap<>();

    /** Not yet seen by a tick. */
    private static final long UNSEEN = Long.MIN_VALUE;

    /**
     * How long a key whose own chunk is not loaded stays queued. {@code ChunkEvent.Load} fires while the
     * chunk is still being promoted, before {@code getChunkNow} can return it, so a key must survive a
     * few ticks of "not loaded" or it would be lost with no later event to queue it again.
     */
    static final long UNLOADED_GRACE_TICKS = 100;

    /** What the tick does with a queued key. */
    enum Step { STAMP, WAIT, DROP }

    /**
     * {@link Step#STAMP} once the chunk and its neighbours are all loaded; {@link Step#WAIT} while its own
     * chunk is loaded (a neighbour is still coming) or it was queued less than {@link #UNLOADED_GRACE_TICKS}
     * ago; else {@link Step#DROP} — the chunk is gone, and its next {@code ChunkEvent.Load} queues it again.
     */
    static Step step(boolean ready, boolean ownChunkLoaded, long ticksQueued) {
        if (ready) return Step.STAMP;
        if (ownChunkLoaded || ticksQueued < UNLOADED_GRACE_TICKS) return Step.WAIT;
        return Step.DROP;
    }

    private StairsPlatformPending() {}

    public static StairsPlatformPending get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(StairsPlatformPending::new, (tag, registries) -> load(tag)), NAME);
    }

    /** File {@code job} for each of {@code chunks}; they are checked on the next tick in case already loaded. */
    public static void file(ServerLevel level, Job job, List<Long> chunks) {
        if (chunks.isEmpty()) return;
        StairsPlatformPending data = get(level);
        synchronized (data) {
            for (long c : chunks) data.byChunk.computeIfAbsent(c, k -> new ArrayList<>()).add(job);
            data.setDirty();
        }
        queue(level.dimension(), chunks);
    }

    /**
     * Add {@code keys} to the level's check set. Atomic with {@link #dropIfDrained}, so a key a worldgen
     * thread files can never land in a set the tick has just thrown away.
     */
    private static void queue(ResourceKey<Level> dimension, java.util.Collection<Long> keys) {
        TO_CHECK.compute(dimension, (k, map) -> {
            Map<Long, Long> out = map != null ? map : new ConcurrentHashMap<>();
            // A re-queue (a neighbour arrived) restarts the grace: the chunk is evidently near.
            for (long key : keys) out.put(key, UNSEEN);
            return out;
        });
    }

    /** Forget the level's check set once it is empty, so the tick can return at once again. */
    private static void dropIfDrained(ResourceKey<Level> dimension) {
        TO_CHECK.computeIfPresent(dimension, (k, map) -> map.isEmpty() ? null : map);
    }

    /** The 3×3 chunks centred on {@code chunkKey} ({@link ChunkPos#toLong}), the centre first. */
    static long[] neighbourhood(long chunkKey) {
        int cx = ChunkPos.getX(chunkKey);
        int cz = ChunkPos.getZ(chunkKey);
        long[] out = new long[9];
        out[0] = chunkKey;
        int i = 1;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                out[i++] = ChunkPos.asLong(cx + dx, cz + dz);
            }
        }
        return out;
    }

    /** True once {@code chunkKey} and all eight chunks around it are {@code loaded}: safe to stamp on the live level. */
    static boolean ready(long chunkKey, java.util.function.LongPredicate loaded) {
        for (long k : neighbourhood(chunkKey)) {
            if (!loaded.test(k)) return false;
        }
        return true;
    }

    private synchronized List<Job> take(long chunk) {
        List<Job> jobs = byChunk.remove(chunk);
        if (jobs != null) setDirty();
        return jobs;
    }

    private synchronized boolean owes(long chunk) {
        return byChunk.containsKey(chunk);
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        // This chunk may be the owed one, or the last neighbour an owed one was waiting for.
        StairsPlatformPending data = get(level);
        List<Long> owed = null;
        for (long key : neighbourhood(event.getChunk().getPos().toLong())) {
            if (!data.owes(key)) continue;
            if (owed == null) owed = new ArrayList<>(1);
            owed.add(key);
        }
        // Not inline: the chunk is mid-promotion here. The tick stamps it once it is published.
        if (owed != null) queue(level.dimension(), owed);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (TO_CHECK.isEmpty()) return;
        for (ServerLevel level : event.getServer().getAllLevels()) {
            Map<Long, Long> keys = TO_CHECK.get(level.dimension());
            if (keys == null) continue;
            if (keys.isEmpty()) {
                dropIfDrained(level.dimension());
                continue;
            }
            StairsPlatformPending data = get(level);
            long now = level.getGameTime();
            java.util.function.LongPredicate loaded =
                k -> level.getChunkSource().getChunkNow(ChunkPos.getX(k), ChunkPos.getZ(k)) != null;
            for (Iterator<Map.Entry<Long, Long>> it = keys.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<Long, Long> entry = it.next();
                long key = entry.getKey();
                int cx = ChunkPos.getX(key);
                int cz = ChunkPos.getZ(key);
                if (entry.getValue() == UNSEEN) entry.setValue(now);
                Step step = step(ready(key, loaded), loaded.test(key), now - entry.getValue());
                if (step == Step.WAIT) continue;
                it.remove();
                if (step == Step.DROP) continue;
                List<Job> jobs = data.take(key);
                if (jobs == null) continue;
                BoundingBox region = new BoundingBox(cx << 4, level.getMinBuildHeight(), cz << 4,
                    (cx << 4) + 15, level.getMaxBuildHeight() - 1, (cz << 4) + 15);
                for (Job job : jobs) {
                    try {
                        StairsPlatformStamp.stamp(level, level, job.name(), job.centerX(), job.stairsCentreZ(),
                            job.deckY(), job.flipped(), job.carve(), job.corridorMinZ(), job.corridorMaxZ(),
                            region, level.getSeed());
                    } catch (RuntimeException e) {
                        LOGGER.warn("[stairs.platform] deferred stamp of '{}' at x={} into chunk {},{} failed",
                            job.name(), job.centerX(), cx, cz, e);
                    }
                }
            }
            dropIfDrained(level.dimension());
        }
    }

    private static StairsPlatformPending load(CompoundTag tag) {
        StairsPlatformPending data = new StairsPlatformPending();
        ListTag list = tag.getList("chunks", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            List<Job> jobs = new ArrayList<>();
            ListTag jl = e.getList("jobs", Tag.TAG_COMPOUND);
            for (int j = 0; j < jl.size(); j++) jobs.add(Job.load(jl.getCompound(j)));
            data.byChunk.put(e.getLong("chunk"), jobs);
        }
        return data;
    }

    @Override
    public synchronized CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<Long, List<Job>> e : byChunk.entrySet()) {
            CompoundTag c = new CompoundTag();
            c.putLong("chunk", e.getKey());
            ListTag jl = new ListTag();
            for (Job j : e.getValue()) jl.add(j.save());
            c.put("jobs", jl);
            list.add(c);
        }
        tag.put("chunks", list);
        return tag;
    }
}
