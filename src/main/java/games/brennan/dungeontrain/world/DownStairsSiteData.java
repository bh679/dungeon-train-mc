package games.brennan.dungeontrain.world;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Every down-stairs shaft this level has stamped, with what it takes to stamp its tunnel-level part
 * again: the side, the surface it climbs to, and the chunk it was stamped from.
 *
 * <p>Why it exists: a shaft and its platform are stamped from one chunk's decoration pass but reach
 * into the next chunk, and a tunnel section that chunk stamps later writes its own air and walls over
 * them. So each chunk, after its own tunnel pass, re-stamps the parts of any neighbouring site that
 * fall in its own columns ({@code TrackGenerator.repairDownStairsAcrossChunks}). Whichever chunk
 * generates first, the blocks come out the same.</p>
 *
 * <p>Metadata only, per level. Mutators are {@code synchronized}: worldgen threads write it.</p>
 */
public final class DownStairsSiteData extends SavedData {

    public static final String NAME = "dungeontrain_down_stairs_sites";
    private static final String TAG_SITES = "sites";

    /**
     * One stamped shaft. {@code ownChunk} is {@code ChunkPos.asLong} of the chunk that stamped it;
     * {@code minX..maxX} is the X span of the shaft and its platform together, so a chunk whose window
     * misses it skips the site without re-stamping anything.
     */
    public record Site(int centerX, boolean flipped, int surfaceY, long ownChunk, int minX, int maxX) {

        /** Whether any of this site's blocks can lie in world X {@code [windowMinX, windowMaxX]}. */
        public boolean reaches(int windowMinX, int windowMaxX) {
            return minX <= windowMaxX && maxX >= windowMinX;
        }
    }

    /**
     * How far a site recorded before spans were saved may reach either side of its centre: the
     * largest platform allowed, so an older world re-stamps every site it did before.
     */
    public static final int LEGACY_REACH = games.brennan.dungeontrain.track.variant.TrackKind.STAIRS_PLATFORM_MAX.getX();

    private final NavigableMap<Integer, Site> sites = new TreeMap<>();

    DownStairsSiteData() {}

    public static DownStairsSiteData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(DownStairsSiteData::new, (tag, registries) -> load(tag)),
            NAME
        );
    }

    /** Record a shaft that has just been stamped. Re-recording the same X is a no-op. */
    public synchronized void record(Site site) {
        if (!site.equals(sites.put(site.centerX(), site))) setDirty();
    }

    /** Sites whose shaft centre lies in {@code [minX, maxX]}. */
    public synchronized List<Site> within(int minX, int maxX) {
        return new ArrayList<>(sites.subMap(minX, true, maxX, true).values());
    }

    static DownStairsSiteData load(CompoundTag tag) {
        DownStairsSiteData data = new DownStairsSiteData();
        ListTag list = tag.getList(TAG_SITES, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            int x = e.getInt("x");
            boolean hasSpan = e.contains("minX", Tag.TAG_INT) && e.contains("maxX", Tag.TAG_INT);
            Site s = new Site(x, e.getBoolean("side"), e.getInt("surfaceY"), e.getLong("chunk"),
                hasSpan ? e.getInt("minX") : x - LEGACY_REACH, hasSpan ? e.getInt("maxX") : x + LEGACY_REACH);
            data.sites.put(s.centerX(), s);
        }
        return data;
    }

    @Override
    public synchronized CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<Integer, Site> e : sites.entrySet()) {
            Site s = e.getValue();
            CompoundTag entry = new CompoundTag();
            entry.putInt("x", s.centerX());
            entry.putBoolean("side", s.flipped());
            entry.putInt("surfaceY", s.surfaceY());
            entry.putLong("chunk", s.ownChunk());
            entry.putInt("minX", s.minX());
            entry.putInt("maxX", s.maxX());
            list.add(entry);
        }
        tag.put(TAG_SITES, list);
        return tag;
    }
}
