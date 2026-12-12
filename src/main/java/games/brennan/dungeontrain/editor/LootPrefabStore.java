package games.brennan.dungeontrain.editor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.util.BundledNbtScanner;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Named library of per-container loot-pool prefabs. Each prefab records both
 * the pool AND the container block it was saved from so the creative tab can
 * show the right block icon and right-click placement gives the matching
 * vanilla container.
 *
 * <p>Three storage tiers — mirrors
 * {@link games.brennan.dungeontrain.track.variant.TrackVariantStore}:
 *
 * <ol>
 *   <li><b>Bundled resource</b> — {@code /data/dungeontrain/prefabs/loot/<id>.json}
 *       on the classpath. Shipped with the mod jar.</li>
 *   <li><b>Config dir</b> — {@code config/dungeontrain/user/prefabs/loot/<id>.json}.
 *       Per-install override; written by {@link #save}.</li>
 *   <li><b>Empty</b> — caller falls back silently.</li>
 * </ol>
 *
 * <p>Schema:
 * <pre>
 * {
 *   "schemaVersion": 2,
 *   "block": "minecraft:chest",
 *   "fillMin": 0,
 *   "fillMax": -1,
 *   "entries": [
 *     { "id": "minecraft:wheat", "count": 5, "weight": 10 }
 *   ]
 * }
 * </pre>
 * Schema v1 (without {@code block}) is still readable — it falls back to
 * {@code minecraft:chest} so old files don't break.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LootPrefabStore {

    private static final Logger LOGGER = LogUtils.getLogger();

    static {
        // Dropped by TemplateStores.clearCaches() with every other store cache.
        StoreRegistry.register("LootPrefabStore", LootPrefabStore::clear);
    }

    static final String SUBDIR = "prefabs/loot";
    private static final String EXT = ".json";
    public static final int CURRENT_SCHEMA_VERSION = 5;
    private static final ResourceLocation FALLBACK_BLOCK = ResourceLocation.fromNamespaceAndPath("minecraft", "chest");

    /** Prefab authored on a container block (chest, barrel, etc.) — the default. */
    public static final String CATEGORY_LOOT = "loot";
    /** Prefab authored on an armor stand entity. */
    public static final String CATEGORY_ARMOR_STAND = "armor_stand";
    /** Prefab authored on an item frame / glow item frame entity. */
    public static final String CATEGORY_ITEM_FRAME = "item_frame";

    static final String BUNDLED_RESOURCE_PREFIX = "/data/dungeontrain/prefabs/loot/";
    static final String SOURCE_RELATIVE_PATH = "src/main/resources/data/dungeontrain/prefabs/loot";

    public static final Pattern NAME_PATTERN = Pattern.compile("^[a-z0-9_]{1,32}$");

    private static final TreeSet<String> IDS = new TreeSet<>();

    /**
     * Session cache for {@link #load} keyed by lowercased id. Without it every
     * chest placement (carriage and — since the tunnel loot fix — worldgen
     * tunnel) re-reads and re-parses the prefab JSON from disk inside the
     * {@code synchronized} load. Caches misses too (as {@code Optional.empty()}).
     * Invalidated by {@link #save}/{@link #delete} (per key) and
     * {@link #reload}/{@link #clear} (whole cache). {@link Data} and its pool
     * are immutable records, so a cached instance is safe to share across
     * placements and worldgen worker threads.
     */
    private static final java.util.Map<String, Optional<Data>> LOAD_CACHE = new java.util.HashMap<>();

    private LootPrefabStore() {}

    /**
     * A loaded prefab — pool plus the source container block (for the icon)
     * and category (for the creative tab assignment). {@code category} is one
     * of {@link #CATEGORY_LOOT} / {@link #CATEGORY_ARMOR_STAND} /
     * {@link #CATEGORY_ITEM_FRAME}; null or unknown values fall back to
     * {@link #CATEGORY_LOOT} for back-compat with v3 files that pre-date the
     * field.
     */
    public record Data(String id, ResourceLocation sourceBlock, String category, ContainerContentsPool pool) {
        public Data {
            if (category == null || category.isEmpty()) category = CATEGORY_LOOT;
        }
    }

    public static Path directory() {
        return UserContentPaths.dir(SUBDIR);
    }

    public static Path fileFor(String id) {
        return directory().resolve(id + EXT);
    }

    public static String bundledResourceFor(String id) {
        return BUNDLED_RESOURCE_PREFIX + id + EXT;
    }

    public static Path sourceFileFor(String id) {
        return sourceDirectory().resolve(id + EXT);
    }

    public static boolean sourceTreeAvailable() {
        Path resources = resourcesRootOrNull();
        return resources != null && Files.isDirectory(resources) && Files.isWritable(resources);
    }

    public static synchronized List<String> allIds() {
        return new ArrayList<>(IDS);
    }

    public static synchronized boolean contains(String id) {
        return IDS.contains(id.toLowerCase(Locale.ROOT));
    }

    public static boolean isValidName(String name) {
        return name != null && NAME_PATTERN.matcher(name).matches();
    }

    public static synchronized Optional<Data> load(String id) {
        String key = id.toLowerCase(Locale.ROOT);
        Optional<Data> cached = LOAD_CACHE.get(key);
        if (cached != null) return cached;
        Optional<Data> fromConfig = loadFromConfig(key);
        Optional<Data> result = fromConfig.isPresent() ? fromConfig : loadFromResource(key);
        LOAD_CACHE.put(key, result);
        return result;
    }

    public static synchronized boolean save(String id, ContainerContentsPool pool, ResourceLocation sourceBlock,
                                            String category)
        throws IOException {
        if (!isValidName(id)) {
            throw new IOException("Invalid prefab name '" + id + "' — must match " + NAME_PATTERN.pattern());
        }
        if (pool == null || pool.isEmpty()) {
            throw new IOException("Loot prefab needs at least one entry");
        }
        if (sourceBlock == null) sourceBlock = FALLBACK_BLOCK;
        if (category == null || category.isEmpty()) category = CATEGORY_LOOT;
        String key = id.toLowerCase(Locale.ROOT);
        Path file = fileFor(key);
        Files.createDirectories(file.getParent());
        try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            w.write(toJsonText(pool, sourceBlock, category));
        }
        boolean isNew = IDS.add(key);
        LOAD_CACHE.remove(key); // next load re-reads the just-written file
        LOGGER.info("[DungeonTrain] {} loot prefab '{}' (block={}, category={}, {} entries) at {}",
            isNew ? "Saved new" : "Overwrote", key, sourceBlock, category, pool.entries().size(), file);

        // Auto-propagate to source tree when in dev mode so menu edits
        // (BUMP_FILL_MAX, BUMP_WEIGHT, etc.) don't drift away from the bundled
        // resource. Failures are logged but non-fatal — user config is the
        // source of truth; source tree is the dev-only commit target.
        if (EditorDevMode.isEnabled() && sourceTreeAvailable()) {
            try {
                saveToSource(id, pool, sourceBlock, category);
            } catch (IOException e) {
                LOGGER.warn("[DungeonTrain] Auto-propagation to source tree failed for loot prefab '{}': {}",
                    key, e.toString());
            }
        }
        return isNew;
    }

    /**
     * Write the prefab directly into the source tree at
     * {@link #SOURCE_RELATIVE_PATH} so the JSON file is committed via git and
     * shipped on the next mod build. Throws if the source tree isn't writable.
     */
    public static synchronized void saveToSource(String id, ContainerContentsPool pool, ResourceLocation sourceBlock,
                                                  String category)
        throws IOException {
        if (!sourceTreeAvailable()) {
            throw new IOException("Source tree not writable — are you running ./gradlew runClient from a checkout?");
        }
        if (!isValidName(id)) {
            throw new IOException("Invalid prefab name '" + id + "' — must match " + NAME_PATTERN.pattern());
        }
        if (pool == null || pool.isEmpty()) {
            throw new IOException("Loot prefab needs at least one entry");
        }
        if (sourceBlock == null) sourceBlock = FALLBACK_BLOCK;
        if (category == null || category.isEmpty()) category = CATEGORY_LOOT;
        String key = id.toLowerCase(Locale.ROOT);
        Path file = sourceFileFor(key);
        Files.createDirectories(file.getParent());
        try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            w.write(toJsonText(pool, sourceBlock, category));
        }
        LOGGER.info("[DungeonTrain] Wrote bundled loot prefab '{}' (block={}, category={}) to {}",
            key, sourceBlock, category, file);
    }

    /**
     * Copy a previously-saved config-dir prefab into the source tree. Throws
     * if no config copy exists or the source tree isn't writable.
     */
    public static synchronized void promote(String id) throws IOException {
        String key = id.toLowerCase(Locale.ROOT);
        Path src = fileFor(key);
        if (!Files.isRegularFile(src)) {
            throw new IOException("No saved loot prefab '" + key + "' in config dir " + src);
        }
        if (!sourceTreeAvailable()) {
            throw new IOException("Source tree not writable — are you running ./gradlew runClient from a checkout?");
        }
        Path dst = sourceFileFor(key);
        Files.createDirectories(dst.getParent());
        Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
        LOGGER.info("[DungeonTrain] Promoted loot prefab '{}' from {} to {}", key, src, dst);
    }

    public static synchronized boolean delete(String id) throws IOException {
        String key = id.toLowerCase(Locale.ROOT);
        Path file = fileFor(key);
        boolean fileExisted = Files.deleteIfExists(file);
        LOAD_CACHE.remove(key); // config copy gone — next load falls back to bundled (if any)
        if (!hasBundled(key)) {
            IDS.remove(key);
        }
        if (fileExisted) {
            LOGGER.info("[DungeonTrain] Deleted loot prefab '{}' (bundled retained: {})",
                key, hasBundled(key));
        }
        return fileExisted;
    }

    public static boolean hasBundled(String id) {
        try (InputStream in = LootPrefabStore.class.getResourceAsStream(bundledResourceFor(id))) {
            return in != null;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Whether a loot prefab id is "committed to repo" — either source-tree
     * JSON exists or the bundled jar already ships it. Mirrors
     * {@link BlockVariantPrefabStore#isCommitted}.
     */
    public static boolean isCommitted(String id) {
        String key = id.toLowerCase(Locale.ROOT);
        if (hasBundled(key)) return true;
        try {
            return sourceTreeAvailable() && Files.exists(sourceFileFor(key));
        } catch (Exception e) {
            return false;
        }
    }

    public static synchronized void reload() {
        IDS.clear();
        LOAD_CACHE.clear(); // config/imported files may have changed on disk
        // Bundled (classpath) tier
        Set<String> bundled = BundledNbtScanner.scanBasenames(
            LootPrefabStore.class, BUNDLED_RESOURCE_PREFIX, LOGGER, EXT);
        for (String name : bundled) {
            if (!isValidName(name)) {
                LOGGER.warn("[DungeonTrain] Ignoring bundled loot prefab with invalid name: {}", name);
                continue;
            }
            IDS.add(name);
        }
        // Config-dir tier — user/prefabs/loot + every imported/<pkg>/prefabs/loot.
        for (String basename : UserContentPaths.listBasenamesAcrossSearchDirs(SUBDIR, EXT)) {
            if (!isValidName(basename)) {
                LOGGER.warn("[DungeonTrain] Ignoring loot prefab with invalid name: {}", basename);
                continue;
            }
            IDS.add(basename);
        }
        LOGGER.info("[DungeonTrain] Loot prefab registry loaded — {} prefab(s) ({} bundled)",
            IDS.size(), bundled.size());
    }

    public static synchronized void clear() {
        IDS.clear();
        LOAD_CACHE.clear();
    }

    // ---- text-level access, for prefabs that travel with a relay build ----

    /**
     * Parse one prefab from its file text, without touching the store. Empty on anything that is
     * not a readable prefab document — the caller is comparing or previewing, and a document that
     * will not parse is one it should say nothing about.
     */
    public static Optional<Data> parse(String id, String jsonText) {
        if (id == null || jsonText == null || jsonText.isBlank()) return Optional.empty();
        try (Reader r = new java.io.StringReader(jsonText)) {
            return parseData(r, id.toLowerCase(Locale.ROOT));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /**
     * One pool as prefab-document text, every field kept — what a placed vault carries in its block
     * entity so it can roll each player's reward later ({@link VaultLoot}). Read back with
     * {@link #poolFromText}.
     */
    public static String poolText(ContainerContentsPool pool, ResourceLocation sourceBlock) {
        return toJsonText(pool, sourceBlock, CATEGORY_LOOT);
    }

    /** The pool in text written by {@link #poolText}; empty when the text will not parse. */
    public static Optional<ContainerContentsPool> poolFromText(String jsonText) {
        return parse("embedded", jsonText).map(Data::pool);
    }

    /** Whether this install holds {@code id} in the config tier (user-authored, or an override). */
    public static boolean hasConfigFile(String id) {
        return id != null && UserContentPaths.findFile(SUBDIR, id.toLowerCase(Locale.ROOT) + EXT) != null;
    }

    /**
     * The text of prefab {@code id} as this install has it — the config tier first, then the
     * bundled resource — or empty when it has neither. The same resolution order {@link #load}
     * uses, at the level of the file rather than the parsed pool.
     */
    public static Optional<String> localText(String id) {
        if (id == null) return Optional.empty();
        String key = id.toLowerCase(Locale.ROOT);
        Path file = UserContentPaths.findFile(SUBDIR, key + EXT);
        try {
            if (file != null) return Optional.of(Files.readString(file, StandardCharsets.UTF_8));
            try (InputStream in = LootPrefabStore.class.getResourceAsStream(bundledResourceFor(key))) {
                if (in == null) return Optional.empty();
                return Optional.of(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Could not read loot prefab '{}': {}", key, e.toString());
            return Optional.empty();
        }
    }

    /**
     * Write prefab {@code id} into the config tier from its file text, verbatim, and register it.
     * The relay-install counterpart of {@link #save}: the text is another install's file, already
     * in the store's own format, and re-encoding it here would make this a second writer to keep
     * in step with {@link #toJsonText}. Validated by parsing first — a document that will not parse
     * is refused rather than filed where {@link #load} would choke on it.
     */
    public static synchronized void writeText(String id, String jsonText) throws IOException {
        if (!isValidName(id)) {
            throw new IOException("Invalid prefab name '" + id + "' — must match " + NAME_PATTERN.pattern());
        }
        if (parse(id, jsonText).isEmpty()) {
            throw new IOException("Loot prefab '" + id + "' is not a readable prefab document");
        }
        String key = id.toLowerCase(Locale.ROOT);
        Path file = fileFor(key);
        Files.createDirectories(file.getParent());
        Files.writeString(file, jsonText, StandardCharsets.UTF_8);
        IDS.add(key);
        LOAD_CACHE.remove(key);
        LOGGER.info("[DungeonTrain] Installed loot prefab '{}' at {}", key, file);
    }

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        reload();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        clear();
    }

    private static Optional<Data> loadFromConfig(String key) {
        Path file = UserContentPaths.findFile(SUBDIR, key + EXT);
        if (file == null) return Optional.empty();
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return parseData(r, key);
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] Failed to read loot prefab '{}' from config: {}", key, e.toString());
            return Optional.empty();
        }
    }

    private static Optional<Data> loadFromResource(String key) {
        String resource = bundledResourceFor(key);
        try (InputStream in = LootPrefabStore.class.getResourceAsStream(resource)) {
            if (in == null) return Optional.empty();
            try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                return parseData(r, key);
            }
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] Failed to read bundled loot prefab '{}': {}", key, e.toString());
            return Optional.empty();
        }
    }

    private static Optional<Data> parseData(Reader reader, String key) {
        JsonElement root = JsonParser.parseReader(reader);
        if (!root.isJsonObject()) return Optional.empty();
        JsonObject obj = root.getAsJsonObject();
        ResourceLocation block = FALLBACK_BLOCK;
        if (obj.has("block") && obj.get("block").isJsonPrimitive()) {
            ResourceLocation parsed = ResourceLocation.tryParse(obj.get("block").getAsString());
            if (parsed != null) block = parsed;
        }
        // v4+: explicit category for tab routing. v3 files default to "loot"
        // — the Data record's compact constructor coerces null/empty too.
        String category = obj.has("category") && obj.get("category").isJsonPrimitive()
            ? obj.get("category").getAsString()
            : CATEGORY_LOOT;
        int fillMin = obj.has("fillMin") && obj.get("fillMin").isJsonPrimitive()
            ? obj.get("fillMin").getAsInt() : 0;
        int fillMax = obj.has("fillMax") && obj.get("fillMax").isJsonPrimitive()
            ? obj.get("fillMax").getAsInt() : ContainerContentsPool.FILL_ALL;
        String vaultKey = obj.has("vaultKey") && obj.get("vaultKey").isJsonPrimitive()
            ? obj.get("vaultKey").getAsString() : ContainerContentsPool.DEFAULT_VAULT_KEY;
        List<ContainerContentsEntry> entries = parseEntries(obj);
        return Optional.of(new Data(key, block, category,
            new ContainerContentsPool(entries, fillMin, fillMax, vaultKey, parseBest(obj))));
    }

    /**
     * The vault's Best tier ({@link ContainerContentsPool.Tier#BEST}), from {@code "best": {fillMin, fillMax,
     * entries}}; null when the file has none (every v4 file).
     */
    @Nullable
    static ContainerContentsPool parseBest(JsonObject obj) {
        if (!obj.has("best") || !obj.get("best").isJsonObject()) return null;
        JsonObject b = obj.getAsJsonObject("best");
        int min = b.has("fillMin") && b.get("fillMin").isJsonPrimitive()
            ? b.get("fillMin").getAsInt() : ContainerContentsPool.BEST_DEFAULT_FILL;
        int max = b.has("fillMax") && b.get("fillMax").isJsonPrimitive()
            ? b.get("fillMax").getAsInt() : ContainerContentsPool.BEST_DEFAULT_FILL;
        return new ContainerContentsPool(parseEntries(b), min, max);
    }

    /** The {@code "entries"} array of {@code obj}, skipping anything malformed. */
    private static List<ContainerContentsEntry> parseEntries(JsonObject obj) {
        List<ContainerContentsEntry> entries = new ArrayList<>();
        if (obj.has("entries") && obj.get("entries").isJsonArray()) {
            JsonArray arr = obj.getAsJsonArray("entries");
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) continue;
                JsonObject e = el.getAsJsonObject();
                if (!e.has("id") || !e.get("id").isJsonPrimitive()) continue;
                String idStr = e.get("id").getAsString();
                ResourceLocation rl = ResourceLocation.tryParse(idStr);
                if (rl == null) continue;
                int count = e.has("count") && e.get("count").isJsonPrimitive()
                    ? e.get("count").getAsInt() : 1;
                int minCount = e.has("minCount") && e.get("minCount").isJsonPrimitive()
                    ? e.get("minCount").getAsInt() : ContainerContentsEntry.DEFAULT_MIN_COUNT;
                int weight = e.has("weight") && e.get("weight").isJsonPrimitive()
                    ? e.get("weight").getAsInt() : 1;
                boolean randDur = e.has("randDur") && e.get("randDur").isJsonPrimitive()
                    ? e.get("randDur").getAsBoolean()
                    : ContainerContentsEntry.DEFAULT_RANDOM_DURABILITY;
                int durChance = e.has("durChance") && e.get("durChance").isJsonPrimitive()
                    ? e.get("durChance").getAsInt()
                    : ContainerContentsEntry.DEFAULT_DURABILITY_CHANCE;
                boolean randEnch = e.has("randEnch") && e.get("randEnch").isJsonPrimitive()
                    ? e.get("randEnch").getAsBoolean()
                    : ContainerContentsEntry.DEFAULT_RANDOM_ENCHANTMENT;
                int enchChance = e.has("enchChance") && e.get("enchChance").isJsonPrimitive()
                    ? e.get("enchChance").getAsInt()
                    : ContainerContentsEntry.DEFAULT_ENCHANTMENT_CHANCE;
                int slotOverride = e.has("slot") && e.get("slot").isJsonPrimitive()
                    ? e.get("slot").getAsInt()
                    : ContainerContentsEntry.SLOT_AUTO;
                ResourceLocation potionId = e.has("potion") && e.get("potion").isJsonPrimitive()
                    ? ResourceLocation.tryParse(e.get("potion").getAsString())
                    : null;
                boolean scale = e.has("scale") && e.get("scale").isJsonPrimitive()
                    ? e.get("scale").getAsBoolean()
                    : ContainerContentsEntry.DEFAULT_SCALE_WITH_DISTANCE;
                PotionForm form = e.has("form") && e.get("form").isJsonPrimitive()
                    ? PotionForm.parse(e.get("form").getAsString())
                    : ContainerContentsEntry.DEFAULT_POTION_FORM;
                boolean luck = e.has("luck") && e.get("luck").isJsonPrimitive()
                    ? e.get("luck").getAsBoolean()
                    : ContainerContentsEntry.DEFAULT_INCLUDE_LUCK;
                StoredBook book = ContainerContentsBooks.fromJson(e.get("book"));
                entries.add(new ContainerContentsEntry(rl, count, minCount, weight,
                    randDur, durChance, randEnch, enchChance, slotOverride, potionId, scale, form, book,
                    BookEnchantsCodec.fromJson(e), luck,
                    e.has("contents") && e.get("contents").isJsonPrimitive() ? e.get("contents").getAsString() : null));
            }
        }
        return entries;

    }

    private static String toJsonText(ContainerContentsPool pool, ResourceLocation sourceBlock, String category) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\n");
        sb.append("  \"schemaVersion\": ").append(CURRENT_SCHEMA_VERSION).append(",\n");
        sb.append("  \"block\": \"").append(sourceBlock).append("\",\n");
        sb.append("  \"category\": \"").append(category).append("\",\n");
        if (pool.fillMin() != 0) {
            sb.append("  \"fillMin\": ").append(pool.fillMin()).append(",\n");
        }
        if (pool.fillMax() != ContainerContentsPool.FILL_ALL) {
            sb.append("  \"fillMax\": ").append(pool.fillMax()).append(",\n");
        }
        if (!pool.isDefaultVaultKey()) {
            sb.append("  \"vaultKey\": \"").append(pool.vaultKey()).append("\",\n");
        }
        sb.append("  \"entries\": [");
        appendEntries(sb, pool.entries(), "    ");
        sb.append("\n  ]");
        appendBest(sb, pool.best(), "  ");
        sb.append("\n}\n");
        return sb.toString();
    }

    /** {@code ,"best": {fillMin, fillMax, entries}} at {@code indent}; nothing when {@code best} is null. */
    static void appendBest(StringBuilder sb, @Nullable ContainerContentsPool best, String indent) {
        if (best == null) return;
        sb.append(",\n").append(indent).append("\"best\": {\n");
        sb.append(indent).append("  \"fillMin\": ").append(best.fillMin()).append(",\n");
        sb.append(indent).append("  \"fillMax\": ").append(best.fillMax()).append(",\n");
        sb.append(indent).append("  \"entries\": [");
        appendEntries(sb, best.entries(), indent + "    ");
        sb.append("\n").append(indent).append("  ]\n").append(indent).append("}");
    }

    /** Each entry as one JSON object per line, {@code indent} deep. */
    static void appendEntries(StringBuilder sb, List<ContainerContentsEntry> entries, String indent) {
        boolean first = true;
        for (ContainerContentsEntry e : entries) {
            if (!first) sb.append(",");
            sb.append("\n").append(indent).append("{")
                .append(" \"id\": \"").append(e.itemId().toString()).append("\",")
                .append(" \"count\": ").append(e.count()).append(",")
                .append(" \"weight\": ").append(e.weight()).append(",")
                .append(" \"randDur\": ").append(e.randomDurability()).append(",")
                .append(" \"durChance\": ").append(e.durabilityChance()).append(",")
                .append(" \"randEnch\": ").append(e.randomEnchantment()).append(",")
                .append(" \"enchChance\": ").append(e.enchantmentChance());
            if (e.hasMinCount()) {
                sb.append(", \"minCount\": ").append(e.minCount());
            }
            if (e.slotOverride() != ContainerContentsEntry.SLOT_AUTO) {
                sb.append(", \"slot\": ").append(e.slotOverride());
            }
            if (e.potionId() != null) {
                sb.append(", \"potion\": \"").append(e.potionId()).append("\"");
            }
            if (e.includeLuck()) {
                    sb.append(", \"luck\": true");
                }
                if (!e.scaleWithDistance()) {
                sb.append(", \"scale\": false");
            }
            if (e.potionForm() != PotionForm.ANY) {
                sb.append(", \"form\": \"").append(e.potionForm().id()).append("\"");
            }
            if (e.book() != null) {
                sb.append(", \"book\": ").append(ContainerContentsBooks.toJsonText(e.book()));
            }
            BookEnchantsCodec.appendJson(sb, e.enchants());
            if (e.hasContents()) {
                sb.append(", \"contents\": \"").append(e.contents()).append("\"");
            }
            sb.append(" }");
            first = false;
        }

    }

    private static Path sourceDirectory() {
        Path projectRoot = projectRootOrNull();
        if (projectRoot == null) {
            throw new IllegalStateException(
                "Cannot resolve source directory — FMLPaths.GAMEDIR has no parent."
            );
        }
        return projectRoot.resolve(SOURCE_RELATIVE_PATH);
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

    public static synchronized List<String> snapshotIds() {
        return Collections.unmodifiableList(new ArrayList<>(IDS));
    }
}
