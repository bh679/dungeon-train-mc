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
import java.util.Set;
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

    /** Chunks to look at on the next server tick, per level: just loaded, or just filed. */
    private static final Map<ResourceKey<Level>, Set<Long>> TO_CHECK = new ConcurrentHashMap<>();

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
        TO_CHECK.computeIfAbsent(level.dimension(), k -> ConcurrentHashMap.newKeySet()).addAll(chunks);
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
        long key = event.getChunk().getPos().toLong();
        if (!get(level).owes(key)) return;
        // Not inline: the chunk is mid-promotion here. The tick stamps it once it is published.
        TO_CHECK.computeIfAbsent(level.dimension(), k -> ConcurrentHashMap.newKeySet()).add(key);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (TO_CHECK.isEmpty()) return;
        for (ServerLevel level : event.getServer().getAllLevels()) {
            Set<Long> keys = TO_CHECK.get(level.dimension());
            if (keys == null || keys.isEmpty()) continue;
            StairsPlatformPending data = get(level);
            for (Iterator<Long> it = keys.iterator(); it.hasNext(); ) {
                long key = it.next();
                int cx = ChunkPos.getX(key);
                int cz = ChunkPos.getZ(key);
                // Not loaded yet: it waits for its own ChunkEvent.Load.
                if (level.getChunkSource().getChunkNow(cx, cz) == null) {
                    it.remove();
                    continue;
                }
                it.remove();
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
