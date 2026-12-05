package games.brennan.dungeontrain.track;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.editor.VariantDoc;
import games.brennan.dungeontrain.editor.VariantState;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantBlocks;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The mobs a stairs platform's variant sidecar asks for, waiting for their cell to be live.
 *
 * <p>A platform is stamped on a worldgen thread, into a region the live level cannot add entities to,
 * so {@link StairsPlatformStamp} files each mob pick here and the server tick spawns it once the cell's
 * chunk is entity-ticking, through the same spawner carriages use
 * ({@link CarriageContentsPlacer#spawnVariantMobEntity}).</p>
 *
 * <p><b>Once per cell, ever.</b> The down-stairs cross-chunk repair re-stamps cells the first stamp
 * already wrote, and the mobs are persistent, so a spawn per stamp would pile them up. A cell is
 * keyed by its world position: a key already queued or already spawned is ignored.</p>
 *
 * <p>Per level, saved, so a mob waiting on an unvisited platform survives a restart.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class StairsPlatformMobs extends SavedData {

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String NAME = "dungeontrain_stairs_platform_mobs";

    /** How often the tick looks over the queue. Spawning a second late is fine; scanning every tick is not. */
    static final int CHECK_INTERVAL_TICKS = 20;

    /** Everything needed to re-roll the cell on the server thread: the same pick the stamp made. */
    public record Entry(String name, int localX, int localY, int localZ, int sizeX, int sizeY, int sizeZ,
                        int centerX, int tier, long seed, boolean asAuthored) {

        BlockPos local() { return new BlockPos(localX, localY, localZ); }

        Vec3i size() { return new Vec3i(sizeX, sizeY, sizeZ); }

        CompoundTag save(long worldPos) {
            CompoundTag t = new CompoundTag();
            t.putLong("pos", worldPos);
            t.putString("name", name);
            t.putIntArray("local", new int[] {localX, localY, localZ});
            t.putIntArray("size", new int[] {sizeX, sizeY, sizeZ});
            t.putInt("x", centerX);
            t.putInt("tier", tier);
            t.putLong("seed", seed);
            t.putBoolean("asAuthored", asAuthored);
            return t;
        }

        static Entry load(CompoundTag t) {
            int[] l = t.getIntArray("local");
            int[] s = t.getIntArray("size");
            if (l.length != 3 || s.length != 3) return null;
            return new Entry(t.getString("name"), l[0], l[1], l[2], s[0], s[1], s[2],
                t.getInt("x"), t.getInt("tier"), t.getLong("seed"), t.getBoolean("asAuthored"));
        }
    }

    /** World position ({@link BlockPos#asLong}) → the mob still owed there. */
    private final Map<Long, Entry> queued = new LinkedHashMap<>();
    /** World positions whose mob has been placed (or rolled nothing): never queued again. */
    private final Set<Long> spawned = new HashSet<>();

    /** Set while {@link TrackTestScene} stamps: a test shows every authored mob, onboarding aside. */
    private static final ThreadLocal<Boolean> TEST_SCENE = ThreadLocal.withInitial(() -> false);

    StairsPlatformMobs() {}

    public static StairsPlatformMobs get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(StairsPlatformMobs::new, (tag, registries) -> load(tag)), NAME);
    }

    /** A scope that closes without a checked exception. */
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    /** Mark this thread's stamps as a Track Test scene until the returned scope closes. */
    public static Scope testScene() {
        boolean before = TEST_SCENE.get();
        TEST_SCENE.set(true);
        return () -> TEST_SCENE.set(before);
    }

    /** Whether the current thread is stamping a Track Test scene. */
    public static boolean inTestScene() {
        return TEST_SCENE.get();
    }

    /** File the mob owed at {@code worldPos}. Safe from worldgen threads; a repeat of a known cell is ignored. */
    public static void queue(ServerLevel level, BlockPos worldPos, Entry entry) {
        // A Track Test stamps the live level on the server thread: spawn at once, so a quick re-roll's
        // clear never misses a mob that arrives a tick later into the next scene. Not recorded, so a
        // re-run spawns again.
        if (entry.asAuthored() && level.getServer().isSameThread() && level.isPositionEntityTicking(worldPos)) {
            spawn(level, worldPos, entry);
            return;
        }
        StairsPlatformMobs data = get(level);
        if (data.offer(worldPos.asLong(), entry)) data.setDirty();
    }

    /** Add {@code entry} unless the cell is already queued or spawned. True when it was added. */
    synchronized boolean offer(long worldPos, Entry entry) {
        // A Track Test re-run rebuilds the scene in the same place: its cells spawn again.
        if (entry.asAuthored()) spawned.remove(worldPos);
        if (spawned.contains(worldPos) || queued.containsKey(worldPos)) return false;
        queued.put(worldPos, entry);
        return true;
    }

    /** Take every queued cell {@code live} accepts, marking each spawned so no later stamp re-files it. */
    synchronized List<Map.Entry<Long, Entry>> takeReady(java.util.function.LongPredicate live) {
        List<Map.Entry<Long, Entry>> out = null;
        for (Iterator<Map.Entry<Long, Entry>> it = queued.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, Entry> e = it.next();
            if (!live.test(e.getKey())) continue;
            if (out == null) out = new ArrayList<>();
            out.add(Map.entry(e.getKey(), e.getValue()));
            spawned.add(e.getKey());
            it.remove();
        }
        if (out != null) setDirty();
        return out == null ? List.of() : out;
    }

    synchronized int queuedCount() { return queued.size(); }

    synchronized boolean hasSpawned(long worldPos) { return spawned.contains(worldPos); }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % CHECK_INTERVAL_TICKS != 0) return;
        for (ServerLevel level : event.getServer().getAllLevels()) {
            StairsPlatformMobs data = level.getDataStorage().get(
                new SavedData.Factory<>(StairsPlatformMobs::new, (tag, registries) -> load(tag)), NAME);
            if (data == null || data.queuedCount() == 0) continue;
            for (Map.Entry<Long, Entry> e : data.takeReady(
                    pos -> level.isPositionEntityTicking(BlockPos.of(pos)))) {
                spawn(level, BlockPos.of(e.getKey()), e.getValue());
            }
        }
    }

    /** Re-roll the cell exactly as the stamp did and spawn its mob, if it still rolls one. */
    private static void spawn(ServerLevel level, BlockPos worldPos, Entry entry) {
        try {
            VariantDoc sidecar = TrackVariantBlocks.loadFor(TrackKind.ADJUNCT_STAIRS_PLATFORM, entry.name(),
                entry.size());
            VariantState picked = sidecar.resolve(entry.local(), entry.seed(), entry.centerX(), entry.tier());
            if (picked == null || !picked.isMob()) return;
            int carriageLength = games.brennan.dungeontrain.world.DungeonTrainWorldData
                .get(level.getServer().overworld()).dims().length();
            int pIdx = Math.floorDiv(entry.centerX(), Math.max(1, carriageLength));
            Entity mob = CarriageContentsPlacer.spawnVariantMobEntity(level, worldPos, picked, pIdx,
                entry.seed(), entry.asAuthored());
            if (mob != null) {
                LOGGER.info("[DungeonTrain] Platform '{}' spawned '{}' at {}", entry.name(), picked.entityId(),
                    worldPos.toShortString());
            }
        } catch (RuntimeException ex) {
            LOGGER.warn("[DungeonTrain] Platform '{}' mob at {} failed to spawn", entry.name(),
                worldPos.toShortString(), ex);
        }
    }

    static StairsPlatformMobs load(CompoundTag tag) {
        StairsPlatformMobs data = new StairsPlatformMobs();
        ListTag list = tag.getList("queued", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            Entry e = Entry.load(t);
            if (e != null) data.queued.put(t.getLong("pos"), e);
        }
        for (long p : tag.getLongArray("spawned")) data.spawned.add(p);
        return data;
    }

    @Override
    public synchronized CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<Long, Entry> e : queued.entrySet()) list.add(e.getValue().save(e.getKey()));
        tag.put("queued", list);
        long[] done = new long[spawned.size()];
        int i = 0;
        for (long p : spawned) done[i++] = p;
        tag.put("spawned", new LongArrayTag(done));
        return tag;
    }
}
