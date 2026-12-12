package games.brennan.dungeontrain.trader.consign;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import net.minecraft.Util;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Every item a player has held, in any life and any world: what the trader's item book offers when
 * building an ask (with the items they can craft). Lives at
 * {@code <gameDir>/dungeontrain/stats/<uuid>-items.json} beside the Terra Omnia biome store it is
 * modelled on ({@code advancement/GlobalBiomeProgress}): grow-only, merged with the file on every write,
 * an unparseable file moved aside rather than lost, and never reset. Item ids only.
 *
 * <p>The file is read off the server thread ({@link #preload} at login, else on first use): until it has
 * been read, {@link #items} answers with what this session has added, and the read is merged in when it
 * lands. A file that can't be read (an I/O error), or can't be moved aside, is never written over.</p>
 */
public final class GlobalItemsSeen {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE_NAME_SUFFIX = "-items.json";

    private record Data(List<ResourceLocation> items) {
        static final Codec<Data> CODEC = RecordCodecBuilder.create(in -> in.group(
            ResourceLocation.CODEC.listOf().optionalFieldOf("items", List.of()).forGetter(Data::items)
        ).apply(in, Data::new));
    }

    /** Each cached player's held items, as an immutable set replaced whole on every addition. */
    private static final Map<UUID, Set<ResourceLocation>> CACHE = new ConcurrentHashMap<>();
    /** Players whose file is being, or has been, read. */
    private static final Set<UUID> LOADING = ConcurrentHashMap.newKeySet();

    /** What reading a file found: its items, or that it couldn't be read or couldn't be parsed. */
    private record ReadResult(Set<ResourceLocation> items, boolean ioError, boolean parseError) {
        static ReadResult ok(Set<ResourceLocation> items) {
            return new ReadResult(items, false, false);
        }
    }

    private GlobalItemsSeen() {}

    /** {@code <gameDir>/dungeontrain/stats/<uuid>-items.json}. */
    static Path file(UUID uuid) {
        return PlayerDataPaths.dir(PlayerDataPaths.STATS).resolve(uuid + FILE_NAME_SUFFIX);
    }

    /** Every item {@code uuid} has held, in any life or world, as far as read so far. Never reads on this thread. */
    public static Set<ResourceLocation> items(UUID uuid) {
        preload(uuid);
        return CACHE.getOrDefault(uuid, Set.of());
    }

    /** Start reading {@code uuid}'s file in the background (login); once per session. */
    public static void preload(UUID uuid) {
        if (!LOADING.add(uuid)) return;
        Util.ioPool().execute(() -> {
            ReadResult read = read(file(uuid));
            if (read.ioError()) {
                // Try again on the next use rather than settle for nothing.
                LOADING.remove(uuid);
                return;
            }
            CACHE.merge(uuid, read.items(), (have, loaded) -> {
                Set<ResourceLocation> next = new LinkedHashSet<>(loaded);
                next.addAll(have);
                return Set.copyOf(next);
            });
        });
    }

    /**
     * Add {@code ids} to {@code uuid}'s held items, saving if any are new.
     *
     * @return whether any were new
     */
    public static boolean addAll(UUID uuid, Collection<ResourceLocation> ids) {
        Set<ResourceLocation> have = items(uuid);
        if (have.containsAll(ids)) return false;
        Set<ResourceLocation> grown = CACHE.compute(uuid, (k, old) -> {
            Set<ResourceLocation> next = new LinkedHashSet<>(old != null ? old : Set.of());
            next.addAll(ids);
            return Set.copyOf(next);
        });
        Util.ioPool().execute(() -> save(uuid, grown));
        return true;
    }

    /** Drop the cached copy (logout). Nothing is lost: every addition was already written. */
    public static void evict(UUID uuid) {
        CACHE.remove(uuid);
        LOADING.remove(uuid);
    }

    /** The held items in {@code path}: empty when there is no file; flags an I/O or parse failure. */
    private static ReadResult read(Path path) {
        if (!Files.isRegularFile(path)) return ReadResult.ok(Set.of());
        try (Reader reader = Files.newBufferedReader(path)) {
            JsonElement element = JsonParser.parseReader(reader);
            var result = Data.CODEC.parse(JsonOps.INSTANCE, element);
            if (result.error().isPresent()) {
                LOGGER.error("[DungeonTrain] GlobalItemsSeen: parse failed for {}: {}",
                    path, result.error().get().message());
                return new ReadResult(Set.of(), false, true);
            }
            return ReadResult.ok(result.result().map(d -> Set.copyOf(d.items())).orElse(Set.of()));
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] GlobalItemsSeen: couldn't read {}: {}", path, e.toString());
            return new ReadResult(Set.of(), true, false);
        } catch (RuntimeException e) {
            // Not JSON at all: the same as a file that doesn't parse.
            LOGGER.error("[DungeonTrain] GlobalItemsSeen: couldn't parse {}: {}", path, e.toString());
            return new ReadResult(Set.of(), false, true);
        }
    }

    /**
     * Move an unparseable file aside, so writing a fresh one never destroys what it held.
     *
     * @return whether it was moved (false: leave the file alone and don't write)
     */
    private static boolean keepUnreadable(Path path) {
        Path aside = path.resolveSibling(path.getFileName() + ".unreadable-" + System.currentTimeMillis());
        try {
            Files.move(path, aside);
            LOGGER.error("[DungeonTrain] GlobalItemsSeen: kept unreadable {} as {}", path, aside);
            return true;
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] GlobalItemsSeen: couldn't move unreadable {} aside, not saving: {}", path, e.toString());
            return false;
        }
    }

    /**
     * Write {@code items} atomically. Writes are serialised, and a write never shrinks the file: the set
     * on disk is merged in first, so an older snapshot landing late can never drop an item already saved, and
     * a file that can't be read is moved aside ({@link #keepUnreadable}) rather than written over.
     */
    private static synchronized void save(UUID uuid, Set<ResourceLocation> items) {
        Path path = file(uuid);
        ReadResult read = read(path);
        if (read.ioError()) {
            // It may hold more than this session knows: never write over a file that couldn't be read.
            LOGGER.error("[DungeonTrain] GlobalItemsSeen: not saving {}; the next addition tries again", path);
            return;
        }
        if (read.parseError() && !keepUnreadable(path)) return;
        Set<ResourceLocation> onDisk = read.items();
        Set<ResourceLocation> merged = new LinkedHashSet<>(onDisk);
        merged.addAll(items);
        var result = Data.CODEC.encodeStart(JsonOps.INSTANCE, new Data(List.copyOf(merged)));
        if (result.error().isPresent()) {
            LOGGER.error("[DungeonTrain] GlobalItemsSeen: encode failed: {}", result.error().get().message());
            return;
        }
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        try {
            Files.createDirectories(path.getParent());
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                writer.write(result.result().orElseThrow().toString());
            }
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailed) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] GlobalItemsSeen: couldn't write {}: {}", path, e.toString());
        }
    }
}
