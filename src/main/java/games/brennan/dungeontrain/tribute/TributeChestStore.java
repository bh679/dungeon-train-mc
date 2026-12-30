package games.brennan.dungeontrain.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import games.brennan.dungeontrain.item.CosmicAppleNbtStrip;
import games.brennan.dungeontrain.player.CheckedNbtCache;
import games.brennan.dungeontrain.player.KeptChestFile;
import games.brennan.dungeontrain.player.StoredChestFile;
import games.brennan.dungeontrain.world.SlowDiskSeam;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Each player's Tribute Chest, kept outside the world save because Dungeon Train throws its world away
 * on every death. Stored at {@code <gameDir>/dungeontrain/tribute-chest/<uuid>.dat}, one tag per room
 * key ({@link games.brennan.dungeontrain.portal.tribute.TributeRoomKeys}), so the chest a room shows is
 * the one filled under that room's key.
 *
 * <p>Holds raw item tags ({@code Items}: {@code Slot} + the registry-serialized stack), not stacks: the
 * tags are parsed against the live registries by {@link TributeChestContents}, and a tag that fails to
 * parse is kept, never dropped. Writes are atomic; a file that won't parse is moved aside. A small cache
 * remembers which (player, key) pairs hold anything, for the vault's per-tick nearby-player check.
 * Server thread only.</p>
 *
 * <p>What a hopper brings is only {@link #hold held}: every read here answers with it at once, but the file is
 * written by {@link #flush}, just before anything the items came from is saved. One write per item stopped the
 * game for each on a slow drive, and put the chest's file ahead of the Ender Chest's.</p>
 *
 * <p>Path-parameterised so a test can point it at a temp dir; production uses {@link #DEFAULT}.</p>
 */
public final class TributeChestStore {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final int SIZE = 27;
    public static final String TAG_ITEMS = "Items";
    static final String TAG_SLOT = "Slot";
    private static final String FILE_EXT = ".dat";
    private static final String OWED_EXT = ".owed";

    public static final TributeChestStore DEFAULT = new TributeChestStore(null);

    private final Path fixedDir;
    /** The items tag last read or written for {@code uuid|key}. */
    private final Map<String, ListTag> cache = new ConcurrentHashMap<>();
    /** What the files hold, so an unchanged one is not read again. */
    private final CheckedNbtCache files;
    /** Per player, by room key: chests {@link #hold held} and not in the file yet. */
    private final Map<UUID, Map<String, ListTag>> waiting = new ConcurrentHashMap<>();
    /** Players whose held chest could not be written the last time: nothing more is held until it is. */
    private final Set<UUID> refused = ConcurrentHashMap.newKeySet();

    /** @param dir the folder holding the per-player files, or null to use {@link PlayerDataPaths}. */
    public TributeChestStore(@Nullable Path dir) {
        this(dir, new CheckedNbtCache());
    }

    /** {@link #TributeChestStore(Path)} reaching its files through {@code files}: for a test that refuses some. */
    public TributeChestStore(@Nullable Path dir, CheckedNbtCache files) {
        this.fixedDir = dir;
        this.files = files;
    }

    /** {@code uuid}'s items under {@code key}: entries with a {@code Slot} in {@code [0, SIZE)}. A copy. */
    public ListTag items(UUID uuid, String key) {
        ListTag items = tryItems(uuid, key);
        return items != null ? items : new ListTag();
    }

    /**
     * {@link #items} for opening the chest or adding to it: null when its file can't be read right now. Taking
     * that for an empty chest would have the next save put the emptiness over whatever the file holds.
     */
    @Nullable
    public ListTag tryItems(UUID uuid, String key) {
        ListTag known = cache.get(cacheKey(uuid, key));
        if (known != null) return known.copy();
        CompoundTag root = read(uuid);
        // Not remembered: the file is there, it just could not be read this time.
        if (root == null) return null;
        ListTag items = itemsIn(root, key);
        cache.put(cacheKey(uuid, key), items);
        return items.copy();
    }

    /** Whether {@code uuid} has anything stored under {@code key}. */
    public boolean hasItems(UUID uuid, String key) {
        return !items(uuid, key).isEmpty();
    }

    /**
     * Replace {@code uuid}'s items under {@code key}, straight to disk. False (nothing changed) if the write
     * failed, or the file could not be read to keep the other chests in it. Chests that were only held
     * ({@link #hold}) are written with it.
     */
    public boolean setItems(UUID uuid, String key, ListTag items) {
        ListTag clean = sanitize(items);
        CompoundTag root = read(uuid);
        if (root == null || !write(uuid, withItems(withWaiting(uuid, root), key, clean))) return false;
        cache.put(cacheKey(uuid, key), clean);
        written(uuid);
        return true;
    }

    /**
     * Make {@code items} {@code uuid}'s chest under {@code key} for every reader now, and leave the file to the
     * next {@link #flush}. Only for a chest that {@link #tryItems} just read. False (nothing changed) while an
     * earlier held chest can't be written.
     */
    public boolean hold(UUID uuid, String key, ListTag items) {
        if (refused.contains(uuid) && !flush(uuid)) return false;
        ListTag clean = sanitize(items);
        cache.put(cacheKey(uuid, key), clean);
        waiting.merge(uuid, Map.of(key, clean), TributeChestStore::with);
        return true;
    }

    /**
     * Write what {@code uuid} has {@link #hold held}. Must come before their Ender Chest, or a record of their
     * visit, is written: those no longer hold the items. True when nothing is left waiting.
     */
    public boolean flush(UUID uuid) {
        if (waiting.containsKey(uuid)) {
            CompoundTag root = read(uuid);
            CompoundTag next = root == null ? null : withWaiting(uuid, root);
            if (next == null || !next.equals(root) && !write(uuid, next)) {
                refused.add(uuid);
                return false;
            }
        }
        written(uuid);
        return true;
    }

    /** {@link #flush} for a player who is leaving: a chest that can't be written is owed ({@link #owe}) instead. */
    public boolean flushOrOwe(UUID uuid) {
        if (flush(uuid)) return true;
        boolean ok = true;
        for (Map.Entry<String, ListTag> held : waiting.getOrDefault(uuid, Map.of()).entrySet()) {
            ok &= owe(uuid, held.getKey(), held.getValue());
        }
        return ok;
    }

    /** {@link #flushOrOwe} for everyone: the server is stopping. */
    public void flushAll() {
        for (UUID uuid : Set.copyOf(waiting.keySet())) {
            if (!flushOrOwe(uuid)) LOGGER.error("[DungeonTrain] Tribute Chest {}: what hoppers brought could not be written", file(uuid));
        }
    }

    /** Everything held is in the file. */
    private void written(UUID uuid) {
        waiting.remove(uuid);
        refused.remove(uuid);
    }

    /** {@code root} with {@code uuid}'s held chests in it. */
    private CompoundTag withWaiting(UUID uuid, CompoundTag root) {
        CompoundTag next = root;
        for (Map.Entry<String, ListTag> held : waiting.getOrDefault(uuid, Map.of()).entrySet()) {
            next = withItems(next, held.getKey(), held.getValue());
        }
        return next;
    }

    private static Map<String, ListTag> with(Map<String, ListTag> held, Map<String, ListTag> more) {
        Map<String, ListTag> next = new HashMap<>(held);
        next.putAll(more);
        return Map.copyOf(next);
    }

    /**
     * The chest could not be written and whoever changed it is leaving: keep {@code items}, how {@code uuid}'s
     * chest under {@code key} should stand, in a file of its own beside the chest's. It is put in the chest the
     * next time the chest is read ({@link #read}); until then the chest answers "not now", so nothing is shown,
     * paid out or stored from the older contents. False when that file could not be written either.
     */
    public boolean owe(UUID uuid, String key, ListTag items) {
        Path path = owedFile(uuid);
        CompoundTag owed = KeptChestFile.read(path, files, "Tribute Chest (waiting)");
        if (owed == null) return false;
        try {
            files.write(path, withItems(owed, key, items), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[DungeonTrain] I/O error writing waiting Tribute Chest {}: {}", path, e.toString());
            return false;
        }
        cache.remove(cacheKey(uuid, key));
        waiting.computeIfPresent(uuid, (id, held) -> {
            Map<String, ListTag> rest = new HashMap<>(held);
            rest.remove(key);
            return rest.isEmpty() ? null : Map.copyOf(rest);
        });
        return true;
    }

    /** Whether a chest of {@code uuid}'s is waiting to be written ({@link #owe}). */
    public boolean owes(UUID uuid) {
        return Files.exists(owedFile(uuid));
    }

    /**
     * Every chest {@code uuid} has, whole: for a backup. Empty when there are none, null when the file does not
     * read; the file is never touched. Any thread.
     */
    @Nullable
    public CompoundTag onDisk(UUID uuid) {
        return StoredChestFile.read(file(uuid));
    }

    /**
     * {@link #onDisk} with what is only {@link #hold held} so far, without reading a file that has not changed.
     * Shared: never edit it. Server thread.
     */
    @Nullable
    public CompoundTag current(UUID uuid) {
        CompoundTag root = StoredChestFile.read(file(uuid), files);
        return root == null ? null : withWaiting(uuid, root);
    }

    /** Every player with a chest file, or with a chest waiting to be written ({@link #owe}). */
    public Set<UUID> players() {
        Path dir = dir();
        if (!Files.isDirectory(dir)) return Set.of();
        try (Stream<Path> found = Files.list(dir)) {
            return found.map(p -> playerOf(p.getFileName().toString())).flatMap(Optional::stream)
                .collect(Collectors.toUnmodifiableSet());
        } catch (IOException | UncheckedIOException e) {
            LOGGER.warn("[DungeonTrain] could not list Tribute Chests in {}: {}", dir, e.toString());
            return Set.of();
        }
    }

    /** Whose chest file {@code name} is; empty for any other file. */
    private static Optional<UUID> playerOf(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0 || !(name.endsWith(FILE_EXT) || name.endsWith(OWED_EXT))) return Optional.empty();
        try {
            return Optional.of(UUID.fromString(name.substring(0, dot)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** Forgets what is held too: {@link #flushAll} first. */
    public void clearCache() {
        waiting.clear();
        refused.clear();
        cache.clear();
        files.clear();
    }

    // ---- tag logic (pure) ----

    static ListTag itemsIn(CompoundTag root, String key) {
        return sanitize(root.getCompound(key).getList(TAG_ITEMS, Tag.TAG_COMPOUND));
    }

    static CompoundTag withItems(CompoundTag root, String key, ListTag items) {
        CompoundTag next = root.copy();
        CompoundTag tag = next.getCompound(key);
        tag.put(TAG_ITEMS, sanitize(items));
        next.put(key, tag);
        return next;
    }

    /**
     * Entries with an in-range slot and an item id, one per slot (the first wins), without Cosmic Apples: an apple
     * is left out, and one inside a box or bundle is taken out of it ({@link CosmicAppleNbtStrip}). The chest
     * refuses them on the way in; this keeps one that got past, or was stored before, from reaching a next run.
     */
    static ListTag sanitize(ListTag items) {
        ListTag out = new ListTag();
        boolean[] used = new boolean[SIZE];
        for (int i = 0; i < items.size(); i++) {
            CompoundTag entry = items.getCompound(i);
            if (!entry.contains(TAG_SLOT, Tag.TAG_ANY_NUMERIC) || !entry.contains("id", Tag.TAG_STRING)) continue;
            int slot = entry.getInt(TAG_SLOT);
            if (slot < 0 || slot >= SIZE || used[slot]) continue;
            if (CosmicAppleNbtStrip.isApple(entry)) continue;
            used[slot] = true;
            out.add(CosmicAppleNbtStrip.withoutApples(entry).copy());
        }
        return out;
    }

    // ---- disk ----

    private String cacheKey(UUID uuid, String key) {
        return uuid + "|" + key;
    }

    Path file(UUID uuid) {
        return dir().resolve(uuid + FILE_EXT);
    }

    /** Not a {@code .dat}: backups read only the chests themselves. */
    Path owedFile(UUID uuid) {
        return dir().resolve(uuid + OWED_EXT);
    }

    private Path dir() {
        return fixedDir != null ? fixedDir : PlayerDataPaths.dir(PlayerDataPaths.TRIBUTE_CHEST);
    }

    /**
     * {@code uuid}'s whole file: shared, so never edit it. Null when it can't be read right now
     * ({@link KeptChestFile}): nothing may be written from that.
     */
    @Nullable
    private CompoundTag read(UUID uuid) {
        CompoundTag root = KeptChestFile.read(file(uuid), files, "Tribute Chest");
        return root == null || !owes(uuid) ? root : settled(uuid, root);
    }

    /**
     * {@code root} with the chests that are waiting ({@link #owe}) written into it. Null until every step has
     * landed: the waiting file is only removed after the chest's file holds it, and while it is still there
     * nothing else writes the chest, so doing this again gives the same file.
     */
    @Nullable
    private CompoundTag settled(UUID uuid, CompoundTag root) {
        Path path = owedFile(uuid);
        CompoundTag owed = KeptChestFile.read(path, files, "Tribute Chest (waiting)");
        if (owed == null) return null;
        CompoundTag next = root;
        for (String key : owed.getAllKeys()) next = withItems(next, key, itemsIn(owed, key));
        if (!next.equals(root) && !write(uuid, next)) return null;
        try {
            files.delete(path);
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[DungeonTrain] could not remove waiting Tribute Chest {}: {}", path, e.toString());
            return null;
        }
        for (String key : owed.getAllKeys()) cache.remove(cacheKey(uuid, key));
        LOGGER.info("[DungeonTrain] Tribute Chest {}: {} chest(s) that could not be written earlier are stored now",
            file(uuid), owed.getAllKeys().size());
        return next;
    }

    /** Write beside the file and move over it, so a crash mid-write can't cost the player their chest. */
    private boolean write(UUID uuid, CompoundTag root) {
        Path path = file(uuid);
        SlowDiskSeam.pause();
        try {
            files.write(path, root, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[DungeonTrain] I/O error writing Tribute Chest {}: {}", path, e.toString());
            return false;
        }
    }
}
