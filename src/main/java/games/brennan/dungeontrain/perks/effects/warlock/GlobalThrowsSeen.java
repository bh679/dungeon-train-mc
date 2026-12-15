package games.brennan.dungeontrain.perks.effects.warlock;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import games.brennan.dungeontrain.perks.PerksGate;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowKind;
import net.minecraft.Util;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Which Throwables a player has ever thrown with the perk, in any life and any world: an item's hover text
 * says what it does only once it has been thrown. Lives at {@code <gameDir>/dungeontrain/stats/<uuid>-throws.json}
 * beside the items-held store it is modelled on ({@code trader/consign/GlobalItemsSeen}): grow-only, merged with
 * the file on every write, an unparseable file moved aside rather than lost, and never reset.
 *
 * <p>A perks test world has a record of its own ({@code <uuid>-throws.perktest.json}), as it does for unlocks
 * ({@code PerkProfiles}): throws made testing never reach the real one. Free Play throws count as real.</p>
 *
 * <p>Files are only touched off the server thread.</p>
 */
public final class GlobalThrowsSeen {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String KEY = "throws";

    /** Each cached player's throws, as an immutable set replaced whole on every addition. */
    private static final Map<UUID, Set<ThrowKind>> CACHE = new ConcurrentHashMap<>();
    /** Players whose last write failed: the next throw writes again, new or not. */
    private static final Set<UUID> UNSAVED = ConcurrentHashMap.newKeySet();

    private GlobalThrowsSeen() {}

    /** The record the loaded world uses. Ask on the server thread: the answer changes once the world closes. */
    private static Path file(UUID uuid) {
        return PlayerDataPaths.dir(PlayerDataPaths.STATS).resolve(fileName(uuid, PerksGate.isTestWorld()));
    }

    static String fileName(UUID uuid, boolean testWorld) {
        return uuid + "-throws" + (testWorld ? "." + PerksGate.TEST_PROFILE : "") + ".json";
    }

    /** Every kind {@code uuid} has thrown, as far as read so far. */
    public static Set<ThrowKind> get(UUID uuid) {
        return CACHE.getOrDefault(uuid, Set.of());
    }

    /** Read {@code uuid}'s file in the background (login), then run {@code done} on the reading thread. */
    static void load(UUID uuid, Runnable done) {
        Path path = file(uuid);
        Util.ioPool().execute(() -> {
            try {
                Set<ThrowKind> onDisk = read(path);
                CACHE.merge(uuid, onDisk, GlobalThrowsSeen::union);
            } catch (IOException | RuntimeException e) {
                LOGGER.error("[DungeonTrain] GlobalThrowsSeen: couldn't read {}'s throws: {}", uuid, e.toString());
            }
            done.run();
        });
    }

    /**
     * Remember that {@code uuid} has thrown {@code kind}, saving if that's new.
     *
     * @return whether it was new
     */
    static boolean add(UUID uuid, ThrowKind kind) {
        boolean known = get(uuid).contains(kind);
        if (known && !UNSAVED.contains(uuid)) return false;
        Set<ThrowKind> grown = CACHE.merge(uuid, Set.of(kind), GlobalThrowsSeen::union);
        Path path = file(uuid);
        Util.ioPool().execute(() -> {
            if (save(path, grown)) UNSAVED.remove(uuid);
            else UNSAVED.add(uuid);
        });
        return !known;
    }

    /** Drop the cached copy (logout). */
    static void evict(UUID uuid) {
        CACHE.remove(uuid);
        UNSAVED.remove(uuid);
    }

    static Set<ThrowKind> union(Set<ThrowKind> a, Set<ThrowKind> b) {
        Set<ThrowKind> all = EnumSet.noneOf(ThrowKind.class);
        all.addAll(a);
        all.addAll(b);
        return Set.copyOf(all);
    }

    /**
     * The throws in {@code path}; none when there is no file. A name this version doesn't know is skipped.
     *
     * @throws IOException the file couldn't be read
     * @throws RuntimeException the file isn't what this class writes
     */
    static Set<ThrowKind> read(Path path) throws IOException {
        if (!Files.isRegularFile(path)) return Set.of();
        Set<ThrowKind> out = EnumSet.noneOf(ThrowKind.class);
        for (JsonElement e : JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonArray(KEY)) {
            String name = e.getAsString();
            for (ThrowKind kind : ThrowKind.values()) if (name(kind).equals(name)) out.add(kind);
        }
        return Set.copyOf(out);
    }

    /**
     * Write {@code throwsSeen} atomically, with what the file already holds merged in, so a write never shrinks it.
     * A file that can't be read is left alone; one that can't be parsed is moved aside first.
     *
     * @return whether it was written
     */
    static synchronized boolean save(Path path, Set<ThrowKind> throwsSeen) {
        try {
            Set<ThrowKind> onDisk;
            try {
                onDisk = read(path);
            } catch (RuntimeException unparseable) {
                Path aside = path.resolveSibling(path.getFileName() + ".unreadable-" + System.currentTimeMillis());
                Files.move(path, aside);
                LOGGER.error("[DungeonTrain] GlobalThrowsSeen: kept unreadable {} as {}", path, aside);
                onDisk = Set.of();
            }
            JsonArray names = new JsonArray();
            union(onDisk, throwsSeen).stream().sorted().forEach(kind -> names.add(name(kind)));
            JsonObject root = new JsonObject();
            root.add(KEY, names);
            Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(tmp, root.toString());
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailed) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] GlobalThrowsSeen: couldn't save {}: {}", path, e.toString());
            return false;
        }
    }

    private static String name(ThrowKind kind) {
        return kind.name().toLowerCase(Locale.ROOT);
    }
}
