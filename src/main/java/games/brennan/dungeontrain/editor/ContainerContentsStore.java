package games.brennan.dungeontrain.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.track.variant.TrackKind;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Per-plot sidecar of {@code localPos → ContainerContentsPool}, parallel to
 * the variant block sidecars but stored in its own file so existing variant
 * sidecars stay diff-clean.
 *
 * <p>Keyed by the same plot key system as
 * {@link BlockVariantPlot#key()}: {@code "carriage:<id>"},
 * {@code "contents:<id>"}, {@code "part:<kind>:<name>"},
 * {@code "track:<kind>:<name>"}. The plot key is sanitised into a filename
 * by replacing {@code ':'} with {@code '__'} (colons are illegal on Windows).</p>
 *
 * <p>Storage path: {@code config/dungeontrain/user/containers/<plotKey>.contents.json}.</p>
 *
 * <p><b>Two states per position:</b>
 * <ul>
 *   <li><b>AUTHORED</b> — the local pool stored directly in {@code pools}.
 *       Read/write is local.</li>
 *   <li><b>LINKED</b> — only the link is stored in {@code links}; the pool
 *       is fetched from {@link LootPrefabStore} on every {@link #poolAt} call
 *       so template edits propagate automatically.</li>
 * </ul>
 * The two states are mutually exclusive: {@link #setLink} drops the local
 * pool, {@link #clearLink} snapshots the resolved pool back to local.</p>
 *
 * <p>Schema (v2):
 * <pre>{@code
 * {
 *   "schemaVersion": 2,
 *   "pools": {
 *     "x,y,z": {
 *       "fillMin": 1,
 *       "fillMax": 10,
 *       "vaultKey": "minecraft:ominous_trial_key",   // vaults only; omitted when the default
 *       "entries": [
 *         { "id": "minecraft:diamond", "count": 3, "weight": 5 },
 *         { "id": "minecraft:air", "count": 1, "weight": 20 }
 *       ]
 *     }
 *   },
 *   "links": {
 *     "x,y,z": "loot_prefab_id"
 *   }
 * }
 * }</pre>
 *
 * <p>v1 files (no {@code links} block) load with no links. Older v2 files
 * that ship both pool data <i>and</i> a link for the same position (written
 * before the live-reference refactor) load with the link winning — the local
 * pool data is silently dropped on first load.</p>
 */
public final class ContainerContentsStore {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final int CURRENT_SCHEMA_VERSION = 3;

    public static final String SUBDIR = "containers";
    static final String EXT = ".contents.json";
    private static final String RESOURCE_PREFIX = "/data/dungeontrain/containers/";
    private static final String SOURCE_REL_PATH = "src/main/resources/data/dungeontrain/containers";

    /** Session cache keyed by plot key. */
    private static final Map<String, ContainerContentsStore> CACHE = new HashMap<>();

    static {
        // Dropped by TemplateStores.clearCaches() with every other store cache. Without it a package
        // switch, import, backup restore or a world with the other custom-content choice kept the
        // previous content's loot pools, and the template warm-up then skipped them as cached.
        StoreRegistry.register("ContainerContentsStore", ContainerContentsStore::clearCache);
    }

    /**
     * Plot keys whose document lives somewhere other than the config dir, keyed to that file.
     *
     * <p>One caller: the Train Builder, whose plot key is the constant {@code builder:carriage} for
     * every builder world, and whose document therefore has to live inside the world save (see
     * {@code BuilderStorePaths}) rather than in one shared config file. Registered rather than
     * passed so that every existing entry point — {@link #loadFor}, {@link #save},
     * {@link #invalidate} — keeps working untouched.</p>
     */
    private static final Map<String, Path> PATH_OVERRIDES = new HashMap<>();

    /**
     * Bumped under the lock by every write, invalidation and clear; {@link #prewarm} puts only if it
     * has not moved while the document was read outside the lock.
     */
    private static long generation;

    private final String plotKey;
    private final Map<BlockPos, ContainerContentsPool> pools;
    private final Map<BlockPos, String> links;

    private ContainerContentsStore(String plotKey,
                                   Map<BlockPos, ContainerContentsPool> pools,
                                   Map<BlockPos, String> links) {
        this.plotKey = plotKey;
        this.pools = pools;
        this.links = links;
    }

    /**
     * The plot key a track-side template's pool is stored under — {@code "track:<kind>:<name>"}.
     *
     * <p>Exists so the editor that <b>writes</b> a pool and the placer that <b>reads</b> it derive
     * the key from one place. They did not, and a portal room's authored contents were being looked
     * up under a key that sanitised to a different filename, so every chest in the room rolled
     * nothing.</p>
     */
    public static String trackPlotKey(TrackKind kind, String name) {
        return BlockVariantPlot.trackKey(kind, name);
    }

    /**
     * Point {@code plotKey}'s document at {@code file} instead of the config dir, or pass
     * {@code null} to put it back. Idempotent: re-registering the same file leaves the cached
     * store alone, so a caller that resolves this on every menu open costs one map lookup.
     *
     * <p>An overridden key is also excluded from the dev-mode source write-through in
     * {@link #save} — an unnamed draft has no bundled resource to keep in lockstep with.</p>
     */
    public static synchronized void setPathOverride(String plotKey, @Nullable Path file) {
        generation++;
        if (plotKey == null) return;
        Path previous = file == null ? PATH_OVERRIDES.remove(plotKey) : PATH_OVERRIDES.put(plotKey, file);
        if (!Objects.equals(previous, file)) CACHE.remove(plotKey);
    }

    public static synchronized ContainerContentsStore loadFor(String plotKey) {
        ContainerContentsStore cached = CACHE.get(plotKey);
        if (cached != null) return cached;
        ContainerContentsStore loaded = loadFromDisk(plotKey, PATH_OVERRIDES.get(plotKey));
        CACHE.put(plotKey, loaded);
        return loaded;
    }

    /**
     * Load {@code plotKey}'s store into the cache from a background thread, without holding the lock
     * while it is read and parsed. Puts only while the key is absent and no write, invalidation or
     * clear happened in between; otherwise {@link #loadFor} does its own load later.
     *
     * @return whether a store was put in the cache
     */
    public static boolean prewarm(String plotKey) {
        if (plotKey == null) return false;
        long seen;
        Path override;
        synchronized (ContainerContentsStore.class) {
            if (CACHE.containsKey(plotKey)) return false;
            seen = generation;
            override = PATH_OVERRIDES.get(plotKey);
        }
        // A throw propagates (nothing is cached), so the warm-up counts it as a failure.
        ContainerContentsStore loaded = loadFromDisk(plotKey, override);
        synchronized (ContainerContentsStore.class) {
            if (generation != seen || CACHE.containsKey(plotKey)) return false;
            CACHE.put(plotKey, loaded);
            return true;
        }
    }

    /** Drop session cache (test / world-unload hook). */
    public static synchronized void clearCache() {
        generation++;
        CACHE.clear();
    }

    /**
     * Drop a single plot's cached store so the next {@link #loadFor} re-reads
     * from disk. Called from each plot type's {@code stampPlot} (reset path)
     * so that in-session-only link/pool changes are discarded and the
     * re-stamp sees the last-saved state.
     */
    public static synchronized void invalidate(String plotKey) {
        generation++;
        if (plotKey != null) CACHE.remove(plotKey);
    }

    public String plotKey() { return plotKey; }

    /**
     * Pool at {@code localPos}; never null — empty pool means no entries authored.
     *
     * <p>Resolution order: if the position is LINKED, fetch from
     * {@link LootPrefabStore}; else return the local AUTHORED pool; else
     * return {@link ContainerContentsPool#empty()}. This is the single
     * read-through that lets template edits flow to all linked containers.</p>
     */
    public synchronized ContainerContentsPool poolAt(BlockPos localPos) {
        String linkId = links.get(localPos);
        if (linkId != null) {
            return LootPrefabStore.load(linkId)
                .map(LootPrefabStore.Data::pool)
                .orElseGet(ContainerContentsPool::empty);
        }
        ContainerContentsPool p = pools.get(localPos);
        return p == null ? ContainerContentsPool.empty() : p;
    }

    /** True when {@link #poolAt} would return a non-empty pool. */
    public synchronized boolean hasPoolAt(BlockPos localPos) {
        ContainerContentsPool p = poolAt(localPos);
        return !p.isEmpty();
    }

    /**
     * Write a pool to a position. Drops any link at that position — the
     * caller is taking ownership of the pool data locally.
     */
    public synchronized void putPool(BlockPos localPos, ContainerContentsPool pool) {
        // Drop only when truly default (no entries AND default fill range) so
        // a player who sets Fill before adding any items doesn't lose the
        // setting between clicks.
        if (pool == null || (pool.isEmpty() && pool.isDefaultRange() && pool.isDefaultVaultKey() && pool.best() == null)) {
            pools.remove(localPos);
            links.remove(localPos);
        } else {
            pools.put(localPos.immutable(), pool);
            // Writing a local pool implies the position is no longer a pure
            // link — clear any link so we don't keep both states.
            links.remove(localPos);
        }
    }

    public synchronized boolean removePool(BlockPos localPos) {
        boolean dropped = pools.remove(localPos) != null;
        // Drop the link too — a pool with no entries cannot meaningfully be linked.
        links.remove(localPos);
        return dropped;
    }

    public synchronized java.util.Set<BlockPos> allPositions() {
        java.util.LinkedHashSet<BlockPos> out = new java.util.LinkedHashSet<>(pools.keySet());
        out.addAll(links.keySet());
        return out;
    }

    /** Loot-prefab id this container is linked to, or {@code null} if unlinked. */
    @Nullable
    public synchronized String linkAt(BlockPos localPos) {
        return links.get(localPos);
    }

    /**
     * Establish or replace the link. Drops any local pool at this position —
     * linked containers don't store pool data; they read through to the
     * template via {@link LootPrefabStore}.
     */
    public synchronized void setLink(BlockPos localPos, String prefabId) {
        if (prefabId == null || prefabId.isEmpty()) {
            links.remove(localPos);
            return;
        }
        BlockPos key = localPos.immutable();
        links.put(key, prefabId);
        // Drop the local pool — the template is now the source of truth.
        pools.remove(key);
    }

    /**
     * Drop the link. Snapshots the currently-resolved pool (read-through to
     * the template) into the local pool first, so the user sees the same
     * entries they were viewing before the unlink.
     *
     * <p>Returns true if a link existed.</p>
     */
    public synchronized boolean clearLink(BlockPos localPos) {
        String prev = links.get(localPos);
        if (prev == null) return false;
        // Snapshot the template's current pool to the local store before
        // dropping the link, so the user keeps what they were seeing.
        ContainerContentsPool snapshot = LootPrefabStore.load(prev)
            .map(LootPrefabStore.Data::pool)
            .orElse(null);
        BlockPos key = localPos.immutable();
        links.remove(key);
        if (snapshot != null && !snapshot.isEmpty()) {
            pools.put(key, snapshot);
        }
        return true;
    }

    /**
     * Every distinct loot-prefab id a container here links to, sorted. What a template needs from
     * the prefab library to roll its chests as authored — see {@link TemplateLootPrefabs}.
     */
    public synchronized java.util.SortedSet<String> linkedPrefabIds() {
        return new java.util.TreeSet<>(links.values());
    }

    /** All positions in this store currently linked to {@code prefabId}. */
    public synchronized java.util.List<BlockPos> positionsLinkedTo(String prefabId) {
        if (prefabId == null) return java.util.Collections.emptyList();
        java.util.List<BlockPos> out = new java.util.ArrayList<>();
        for (Map.Entry<BlockPos, String> e : links.entrySet()) {
            if (prefabId.equals(e.getValue())) out.add(e.getKey());
        }
        return out;
    }

    /**
     * Snapshot of every plot key with a stored sidecar on disk under the
     * config dir. Used by {@link ContainerContentsLinkPropagator} to find
     * stores it hasn't loaded into the session cache yet.
     */
    public static java.util.List<String> allKnownPlotKeys() {
        Path dir = UserContentPaths.dir(SUBDIR);
        if (!Files.isDirectory(dir)) return java.util.Collections.emptyList();
        java.util.List<String> keys = new java.util.ArrayList<>();
        try (java.nio.file.DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*" + EXT)) {
            for (Path p : stream) {
                String filename = p.getFileName().toString();
                if (!filename.endsWith(EXT)) continue;
                String safe = filename.substring(0, filename.length() - EXT.length());
                String key = unsafeFilenameToKey(safe);
                if (key != null) keys.add(key);
            }
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Failed to enumerate container stores: {}", e.toString());
        }
        return keys;
    }

    /**
     * Inverse of {@link #safeFilename}. The filename uses {@code '_'} for
     * both colons and slashes so the round-trip isn't perfect — luckily our
     * plot keys never contain underscores in legitimate ids, so we use
     * heuristics by recognising the prefix:
     * {@code carriage_*}, {@code contents_*}, {@code part_*}, {@code track_*}.
     */
    @Nullable
    private static String unsafeFilenameToKey(String safe) {
        // Restore the first '_' after a known prefix back to ':'. For
        // part_/track_ we restore the second '_' too (kind:name pattern).
        if (safe.startsWith("carriage_")) return "carriage:" + safe.substring("carriage_".length());
        if (safe.startsWith("contents_")) return "contents:" + safe.substring("contents_".length());
        if (safe.startsWith("part_")) {
            String rest = safe.substring("part_".length());
            int sep = rest.indexOf('_');
            if (sep < 0) return null;
            return "part:" + rest.substring(0, sep) + ":" + rest.substring(sep + 1);
        }
        if (safe.startsWith("track_")) {
            String rest = safe.substring("track_".length());
            int sep = rest.indexOf('_');
            if (sep < 0) return null;
            // TrackKind ids contain underscores (e.g. "pillar_top"). Restore
            // the kind portion by checking against TrackKind.fromId.
            // Strategy: find the LONGEST prefix of `rest` that maps to a
            // valid TrackKind, then split there.
            String matchedKind = null;
            int matchedLen = -1;
            for (games.brennan.dungeontrain.track.variant.TrackKind k :
                    games.brennan.dungeontrain.track.variant.TrackKind.values()) {
                String kid = k.id();
                if (rest.length() > kid.length()
                    && rest.startsWith(kid)
                    && rest.charAt(kid.length()) == '_'
                    && kid.length() > matchedLen) {
                    matchedKind = kid;
                    matchedLen = kid.length();
                }
            }
            if (matchedKind == null) return null;
            return "track:" + matchedKind + ":" + rest.substring(matchedLen + 1);
        }
        return null;
    }

    public synchronized void save() throws IOException {
        Path file = configPathFor(plotKey);
        Files.createDirectories(file.getParent());
        try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            w.write(toJsonText());
        }
        LOGGER.info("[DungeonTrain] Saved container contents store for {} ({} cells) to {}",
            plotKey, pools.size(), file);

        // Auto-propagate to source tree when in dev mode so menu edits don't
        // drift away from the bundled resource. Failures are logged but
        // non-fatal — user config is the source of truth. An overridden key is
        // an unnamed draft with no bundled resource behind it, so it is skipped.
        if (EditorDevMode.isEnabled() && !PATH_OVERRIDES.containsKey(plotKey) && sourceTreeAvailable()) {
            try {
                saveToSource();
            } catch (IOException e) {
                LOGGER.warn("[DungeonTrain] Auto-propagation to source tree failed for plot {}: {}",
                    plotKey, e.toString());
            }
        }
    }

    /**
     * Write the current in-memory state into the source tree so the link/pool
     * sidecar ships with the next mod build. Mirrors
     * {@link CarriageContentsStore#saveToSource} and the variant-blocks
     * sidecar's source write — the dev-mode write-through that keeps the
     * bundled tier in lockstep with config-dir authoring.
     *
     * <p>A store with no pools and no links has nothing to ship, so it leaves no file: an
     * existing source copy is deleted (a cleared plot must not go on shipping its old loot) and
     * none is created. Nothing sits beneath the bundled tier, so there is nothing an empty file
     * would need to shadow.</p>
     *
     * @throws IOException if the source tree isn't writable (not running from
     *                     a dev checkout) or the write fails.
     */
    public synchronized void saveToSource() throws IOException {
        if (!sourceTreeAvailable()) {
            throw new IOException("Source tree not writable — are you running ./gradlew runClient from a checkout?");
        }
        writeSourceFile(sourcePathFor(plotKey));
    }

    /** {@link #saveToSource} against an explicit source file. Package-private for tests. */
    synchronized void writeSourceFile(Path file) throws IOException {
        if (pools.isEmpty() && links.isEmpty()) {
            deleteEmptySourceFile(plotKey, file);
            return;
        }
        Files.createDirectories(file.getParent());
        try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            w.write(toJsonText());
        }
        LOGGER.info("[DungeonTrain] Wrote bundled container contents store for {} ({} cells, {} links) to {}",
            plotKey, pools.size(), links.size(), file);
    }

    /** Delete the source copy of a plot that has no loot left, with its exploded classpath copy. */
    private static void deleteEmptySourceFile(String plotKey, Path file) throws IOException {
        if (SourceTreeFiles.deleteWithClasspathTwin(file)) {
            LOGGER.info("[DungeonTrain] Deleted bundled container contents store for {} (no pools or links left): {}",
                plotKey, file);
        }
    }

    /**
     * Copy the per-install config-dir sidecar into the source tree so its
     * pools and links ship with the next mod build. Idempotent and best-effort:
     * returns {@code false} (without throwing) when no config-dir file exists,
     * so callers can invoke this unconditionally after promoting the parent
     * template without worrying about whether the plot had any authored
     * container data. A config-dir file with no pools and no links follows the
     * {@link #saveToSource} rule: the source copy is deleted, never written empty.
     *
     * @return {@code true} if a file was copied, {@code false} if there was
     *         nothing to promote.
     * @throws IOException if the source tree isn't writable or the copy fails.
     */
    public static synchronized boolean promoteFor(String plotKey) throws IOException {
        generation++;
        Path src = configPathFor(plotKey);
        if (!Files.isRegularFile(src)) return false;
        if (!sourceTreeAvailable()) {
            throw new IOException("Source tree not writable — are you running ./gradlew runClient from a checkout?");
        }
        return promoteFile(plotKey, src, sourcePathFor(plotKey));
    }

    /** {@link #promoteFor} between explicit files. Package-private for tests. */
    static boolean promoteFile(String plotKey, Path src, Path dst) throws IOException {
        if (isEmptyDocument(Files.readString(src, StandardCharsets.UTF_8))) {
            deleteEmptySourceFile(plotKey, dst);
            return false;
        }
        Files.createDirectories(dst.getParent());
        Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
        LOGGER.info("[DungeonTrain] Promoted container contents sidecar for {} from {} to {}", plotKey, src, dst);
        return true;
    }

    /**
     * Whether {@code json} is a readable document with no pools and no links. Malformed text is
     * <b>not</b> empty, so a damaged config file can never be read as "this plot's loot was cleared".
     */
    private static boolean isEmptyDocument(String json) {
        try {
            JsonElement root = JsonParser.parseString(json);
            return root.isJsonObject()
                && isAbsentOrEmpty(root.getAsJsonObject().get("pools"))
                && isAbsentOrEmpty(root.getAsJsonObject().get("links"));
        } catch (JsonParseException e) {
            return false;
        }
    }

    private static boolean isAbsentOrEmpty(@Nullable JsonElement block) {
        return block == null || (block.isJsonObject() && block.getAsJsonObject().size() == 0);
    }

    /**
     * Move the config-dir sidecar of {@code fromKey} to {@code toKey}, replacing whatever was there.
     * The document names no plot inside it, so the move is the whole rename.
     *
     * @return {@code true} if there was a file to move.
     */
    public static synchronized boolean rename(String fromKey, String toKey) throws IOException {
        generation++;
        Path from = configPathFor(fromKey);
        if (!Files.isRegularFile(from)) return false;
        Path to = configPathFor(toKey);
        Files.createDirectories(to.getParent());
        Files.move(from, to, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        CACHE.remove(fromKey);
        CACHE.remove(toKey);
        return true;
    }

    /**
     * Remove the per-install config-dir sidecar for {@code plotKey} and drop its cached document.
     * The inverse of {@link #save()} — used when the plot's template is deleted outright, so the
     * next template saved under the same key starts with no inherited links or pools.
     *
     * @return {@code true} if a file was removed.
     */
    public static synchronized boolean deleteConfig(String plotKey) throws IOException {
        generation++;
        Path file = configPathFor(plotKey);
        boolean existed = Files.deleteIfExists(file);
        CACHE.remove(plotKey);
        if (existed) LOGGER.info("[DungeonTrain] Deleted container contents sidecar for {} ({})", plotKey, file);
        return existed;
    }

    /**
     * Remove the source-tree copy of {@code plotKey}'s sidecar — the inverse of {@link #promoteFor}
     * / {@link #saveToSource()}, for a dev-mode delete of the plot's template.
     *
     * @return {@code true} if a file was removed; {@code false} when there was nothing to remove or
     *         no writable source tree.
     */
    public static synchronized boolean deleteFromSource(String plotKey) throws IOException {
        generation++;
        if (!sourceTreeAvailable()) return false;
        Path file = sourcePathFor(plotKey);
        boolean existed = SourceTreeFiles.deleteWithClasspathTwin(file);
        if (existed) LOGGER.info("[DungeonTrain] Deleted bundled container contents sidecar for {} ({})", plotKey, file);
        return existed;
    }

    public static boolean sourceTreeAvailable() {
        Path resources = resourcesRootOrNull();
        return resources != null && Files.isDirectory(resources) && Files.isWritable(resources);
    }

    private static Path sourcePathFor(String plotKey) {
        Path dir = sourceDirectoryOrNull();
        if (dir == null) {
            throw new IllegalStateException(
                "Cannot resolve source directory — FMLPaths.GAMEDIR has no parent."
            );
        }
        return dir.resolve(safeFilename(plotKey) + EXT);
    }

    private static Path sourceDirectoryOrNull() {
        Path projectRoot = projectRootOrNull();
        if (projectRoot == null) return null;
        return projectRoot.resolve(SOURCE_REL_PATH);
    }

    private static Path resourcesRootOrNull() {
        Path projectRoot = projectRootOrNull();
        if (projectRoot == null) return null;
        return projectRoot.resolve("src/main/resources");
    }

    private static Path projectRootOrNull() {
        Path gameDir = FMLPaths.GAMEDIR.get();
        return gameDir.getParent();
    }

    /**
     * This store as the JSON text {@link #save} would write.
     *
     * <p>Public for the same reason {@code TrackVariantBlocks.asJsonText} is: the portal-room resize
     * memory carries the pools and links a shrink cropped, and the format they already round-trip
     * through is the right one to carry them in.</p>
     */
    public synchronized String asJsonText() {
        return toJsonText();
    }

    /**
     * Parse a detached store from text produced by {@link #asJsonText}. Never enters {@link #CACHE} —
     * it is a fragment, not the plot's store.
     */
    public static ContainerContentsStore fromJsonText(String plotKey, String json) {
        if (json == null || json.isBlank()) return detached(plotKey);
        return parseFromReader(new java.io.StringReader(json), plotKey, "memory");
    }

    /**
     * An empty store that is nobody's plot — somewhere to collect pools and links before
     * {@link #asJsonText} carries them off. Uncached, so it cannot be mistaken for the real store.
     */
    public static ContainerContentsStore detached(String plotKey) {
        return new ContainerContentsStore(plotKey, new LinkedHashMap<>(), new LinkedHashMap<>());
    }

    private String toJsonText() {
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\n");
        sb.append("  \"schemaVersion\": ").append(CURRENT_SCHEMA_VERSION).append(",\n");
        sb.append("  \"pools\": {");
        boolean first = true;
        for (Map.Entry<BlockPos, ContainerContentsPool> e : pools.entrySet()) {
            if (!first) sb.append(",");
            ContainerContentsPool pool = e.getValue();
            sb.append("\n    \"").append(formatPos(e.getKey())).append("\": {");
            if (pool.fillMin() != 0) {
                sb.append("\n      \"fillMin\": ").append(pool.fillMin()).append(",");
            }
            if (pool.fillMax() != ContainerContentsPool.FILL_ALL) {
                sb.append("\n      \"fillMax\": ").append(pool.fillMax()).append(",");
            }
            if (!pool.isDefaultVaultKey()) {
                sb.append("\n      \"vaultKey\": \"").append(pool.vaultKey()).append("\",");
            }
            sb.append("\n      \"entries\": [");
            boolean firstEntry = true;
            for (ContainerContentsEntry ce : pool.entries()) {
                if (!firstEntry) sb.append(",");
                sb.append("\n        {")
                    .append(" \"id\": \"").append(ce.itemId().toString()).append("\",")
                    .append(" \"count\": ").append(ce.count()).append(",")
                    .append(" \"weight\": ").append(ce.weight()).append(",")
                    .append(" \"randDur\": ").append(ce.randomDurability()).append(",")
                    .append(" \"durChance\": ").append(ce.durabilityChance()).append(",")
                    .append(" \"randEnch\": ").append(ce.randomEnchantment()).append(",")
                    .append(" \"enchChance\": ").append(ce.enchantmentChance());
                if (ce.hasMinCount()) {
                    sb.append(", \"minCount\": ").append(ce.minCount());
                }
                if (ce.slotOverride() != ContainerContentsEntry.SLOT_AUTO) {
                    sb.append(", \"slot\": ").append(ce.slotOverride());
                }
                if (ce.potionId() != null) {
                    sb.append(", \"potion\": \"").append(ce.potionId()).append("\"");
                }
                if (ce.includeLuck()) {
                    sb.append(", \"luck\": true");
                }
                if (!ce.scaleWithDistance()) {
                    sb.append(", \"scale\": false");
                }
                if (ce.potionForm() != PotionForm.ANY) {
                    sb.append(", \"form\": \"").append(ce.potionForm().id()).append("\"");
                }
                if (ce.book() != null) {
                    sb.append(", \"book\": ").append(ContainerContentsBooks.toJsonText(ce.book()));
                }
                BookEnchantsCodec.appendJson(sb, ce.enchants());
                if (ce.hasContents()) {
                    sb.append(", \"contents\": \"").append(ce.contents()).append("\"");
                }
                sb.append(" }");
                firstEntry = false;
            }
            sb.append("\n      ]");
            LootPrefabStore.appendBest(sb, pool.best(), "      ");
            sb.append("\n    }");
            first = false;
        }
        sb.append("\n  }");
        if (!links.isEmpty()) {
            sb.append(",\n  \"links\": {");
            boolean firstLink = true;
            for (Map.Entry<BlockPos, String> e : links.entrySet()) {
                if (!firstLink) sb.append(",");
                sb.append("\n    \"").append(formatPos(e.getKey())).append("\": \"")
                    .append(e.getValue()).append("\"");
                firstLink = false;
            }
            sb.append("\n  }");
        }
        sb.append("\n}\n");
        return sb.toString();
    }

    private static ContainerContentsStore loadFromDisk(String plotKey, @Nullable Path override) {
        if (override != null) {
            // No bundled-resource fallback: an overridden key is a draft that belongs to one world,
            // and there is no shipped document it could sensibly fall back to.
            if (!Files.isRegularFile(override)) {
                return new ContainerContentsStore(plotKey, new LinkedHashMap<>(), new LinkedHashMap<>());
            }
            try (Reader r = Files.newBufferedReader(override, StandardCharsets.UTF_8)) {
                return parseFromReader(r, plotKey, override.toString());
            } catch (IOException e) {
                LOGGER.error("[DungeonTrain] Failed to read container contents store {}: {}",
                    override, e.toString());
                return new ContainerContentsStore(plotKey, new LinkedHashMap<>(), new LinkedHashMap<>());
            }
        }
        Path file = UserContentPaths.findFile(SUBDIR, safeFilename(plotKey) + EXT);
        if (file != null) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                return parseFromReader(r, plotKey, file.toString());
            } catch (IOException e) {
                LOGGER.error("[DungeonTrain] Failed to read container contents store {}: {}", file, e.toString());
                return new ContainerContentsStore(plotKey, new LinkedHashMap<>(), new LinkedHashMap<>());
            }
        }
        // Fallback to bundled resource so authored pools ship with the mod.
        // Mirrors CarriageContentsVariantBlocks's two-tier load path.
        String resource = RESOURCE_PREFIX + safeFilename(plotKey) + EXT;
        try (InputStream in = ContainerContentsStore.class.getResourceAsStream(resource)) {
            if (in == null) return new ContainerContentsStore(plotKey, new LinkedHashMap<>(), new LinkedHashMap<>());
            try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                return parseFromReader(r, plotKey, "bundled " + resource);
            }
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] Failed to read bundled container contents store {}: {}", resource, e.toString());
            return new ContainerContentsStore(plotKey, new LinkedHashMap<>(), new LinkedHashMap<>());
        }
    }

    private static ContainerContentsStore parseFromReader(Reader r, String plotKey, String origin) {
        try {
            JsonElement root = JsonParser.parseReader(r);
            if (!root.isJsonObject()) {
                LOGGER.warn("[DungeonTrain] Container contents store {} not a JSON object — ignoring.", origin);
                return new ContainerContentsStore(plotKey, new LinkedHashMap<>(), new LinkedHashMap<>());
            }
            JsonObject obj = root.getAsJsonObject();
            if (obj.has("schemaVersion") && obj.get("schemaVersion").getAsInt() > CURRENT_SCHEMA_VERSION) {
                LOGGER.warn("[DungeonTrain] Container contents store {} schemaVersion {} > {} — best-effort.",
                    origin, obj.get("schemaVersion").getAsInt(), CURRENT_SCHEMA_VERSION);
            }
            Map<BlockPos, ContainerContentsPool> out = new LinkedHashMap<>();
            if (obj.has("pools") && obj.get("pools").isJsonObject()) {
                JsonObject pools = obj.getAsJsonObject("pools");
                for (Map.Entry<String, JsonElement> e : pools.entrySet()) {
                    BlockPos pos = parsePos(e.getKey());
                    if (pos == null) continue;
                    JsonElement value = e.getValue();
                    JsonArray arr;
                    int fillMin = 0;
                    int fillMax = ContainerContentsPool.FILL_ALL;
                    String vaultKey = ContainerContentsPool.DEFAULT_VAULT_KEY;
                    ContainerContentsPool best = null;
                    if (value.isJsonArray()) {
                        // Legacy form (no fill fields).
                        arr = value.getAsJsonArray();
                    } else if (value.isJsonObject()) {
                        JsonObject po = value.getAsJsonObject();
                        // v1 stored fillCount (single value); promote to both
                        // min and max so legacy data round-trips with fixed K.
                        if (po.has("fillCount")) {
                            int legacy = po.get("fillCount").getAsInt();
                            fillMin = legacy == ContainerContentsPool.FILL_ALL ? 0 : legacy;
                            fillMax = legacy;
                        }
                        if (po.has("fillMin")) fillMin = po.get("fillMin").getAsInt();
                        if (po.has("fillMax")) fillMax = po.get("fillMax").getAsInt();
                        if (po.has("vaultKey")) vaultKey = po.get("vaultKey").getAsString();
                        best = LootPrefabStore.parseBest(po);
                        if (!po.has("entries") || !po.get("entries").isJsonArray()) continue;
                        arr = po.getAsJsonArray("entries");
                    } else {
                        continue;
                    }
                    List<ContainerContentsEntry> entries = new ArrayList<>(arr.size());
                    for (JsonElement el : arr) {
                        if (!el.isJsonObject()) continue;
                        JsonObject eo = el.getAsJsonObject();
                        if (!eo.has("id")) continue;
                        ResourceLocation id = ResourceLocation.tryParse(eo.get("id").getAsString());
                        if (id == null) continue;
                        int count = eo.has("count") ? eo.get("count").getAsInt() : 1;
                        int minCount = eo.has("minCount") && eo.get("minCount").isJsonPrimitive()
                            ? eo.get("minCount").getAsInt()
                            : ContainerContentsEntry.DEFAULT_MIN_COUNT;
                        int weight = eo.has("weight") ? eo.get("weight").getAsInt() : 1;
                        boolean randDur = eo.has("randDur")
                            ? eo.get("randDur").getAsBoolean()
                            : ContainerContentsEntry.DEFAULT_RANDOM_DURABILITY;
                        int durChance = eo.has("durChance")
                            ? eo.get("durChance").getAsInt()
                            : ContainerContentsEntry.DEFAULT_DURABILITY_CHANCE;
                        boolean randEnch = eo.has("randEnch")
                            ? eo.get("randEnch").getAsBoolean()
                            : ContainerContentsEntry.DEFAULT_RANDOM_ENCHANTMENT;
                        int enchChance = eo.has("enchChance")
                            ? eo.get("enchChance").getAsInt()
                            : ContainerContentsEntry.DEFAULT_ENCHANTMENT_CHANCE;
                        int slotOverride = eo.has("slot")
                            ? eo.get("slot").getAsInt()
                            : ContainerContentsEntry.SLOT_AUTO;
                        ResourceLocation potionId = eo.has("potion") && eo.get("potion").isJsonPrimitive()
                            ? ResourceLocation.tryParse(eo.get("potion").getAsString())
                            : null;
                        boolean scale = eo.has("scale") && eo.get("scale").isJsonPrimitive()
                            ? eo.get("scale").getAsBoolean()
                            : ContainerContentsEntry.DEFAULT_SCALE_WITH_DISTANCE;
                        PotionForm form = eo.has("form") && eo.get("form").isJsonPrimitive()
                            ? PotionForm.parse(eo.get("form").getAsString())
                            : ContainerContentsEntry.DEFAULT_POTION_FORM;
                        boolean luck = eo.has("luck") && eo.get("luck").isJsonPrimitive()
                            ? eo.get("luck").getAsBoolean()
                            : ContainerContentsEntry.DEFAULT_INCLUDE_LUCK;
                        StoredBook book = ContainerContentsBooks.fromJson(eo.get("book"));
                        entries.add(new ContainerContentsEntry(id, count, minCount, weight,
                            randDur, durChance, randEnch, enchChance, slotOverride, potionId, scale, form, book,
                            BookEnchantsCodec.fromJson(eo), luck,
                            eo.has("contents") && eo.get("contents").isJsonPrimitive()
                                ? eo.get("contents").getAsString() : null));
                    }
                    if (!entries.isEmpty() || (best != null && !best.isEmpty())) {
                        out.put(pos.immutable(), new ContainerContentsPool(entries, fillMin, fillMax, vaultKey, best));
                    }
                }
            }
            Map<BlockPos, String> linksOut = new LinkedHashMap<>();
            if (obj.has("links") && obj.get("links").isJsonObject()) {
                JsonObject linksObj = obj.getAsJsonObject("links");
                for (Map.Entry<String, JsonElement> e : linksObj.entrySet()) {
                    BlockPos pos = parsePos(e.getKey());
                    if (pos == null) continue;
                    if (!e.getValue().isJsonPrimitive()) continue;
                    String linkId = e.getValue().getAsString();
                    if (linkId == null || linkId.isEmpty()) continue;
                    linksOut.put(pos.immutable(), linkId);
                }
            }
            // If a position appears in both pools and links (legacy v2 file
            // written before the live-reference refactor), the link wins —
            // drop the duplicate local pool data so we don't accidentally
            // serve stale entries.
            for (BlockPos linked : linksOut.keySet()) {
                out.remove(linked);
            }
            if (!TemplatePrewarm.isQuietThread()) {
                LOGGER.info("[DungeonTrain] Loaded container contents store {} ({} cells, {} links) from {}",
                    plotKey, out.size(), linksOut.size(), origin);
            }
            return new ContainerContentsStore(plotKey, out, linksOut);
        } catch (Exception e) {
            LOGGER.error("[DungeonTrain] Failed to parse container contents store {}: {}", origin, e.toString());
            return new ContainerContentsStore(plotKey, new LinkedHashMap<>(), new LinkedHashMap<>());
        }
    }

    /**
     * The filename this store keeps {@code plotKey} under, extension included — what
     * {@link TemplateSidecars} carries between installs. Stated here rather than rebuilt there so
     * the sanitising rule below stays this class's business.
     */
    public static String basenameFor(String plotKey) {
        return safeFilename(plotKey) + EXT;
    }

    private static String safeFilename(String plotKey) {
        return plotKey.replace(':', '_').replace('/', '_').toLowerCase(Locale.ROOT);
    }

    private static Path configPathFor(String plotKey) {
        Path override = PATH_OVERRIDES.get(plotKey);
        if (override != null) return override;
        return UserContentPaths.dir(SUBDIR).resolve(safeFilename(plotKey) + EXT);
    }

    @Nullable
    private static BlockPos parsePos(String key) {
        String[] parts = key.split(",");
        if (parts.length != 3) return null;
        try {
            return new BlockPos(
                Integer.parseInt(parts[0].trim()),
                Integer.parseInt(parts[1].trim()),
                Integer.parseInt(parts[2].trim())
            );
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String formatPos(BlockPos p) {
        return p.getX() + "," + p.getY() + "," + p.getZ();
    }
}
