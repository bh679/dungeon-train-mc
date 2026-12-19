package games.brennan.dungeontrain.player;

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
 * Every crafting recipe a player has unlocked, in any life and any world, so a new run's recipe book
 * starts with them ({@link RecipeCarryOver}). Lives at {@code <gameDir>/dungeontrain/stats/<uuid>-recipes.json}
 * beside {@link games.brennan.dungeontrain.advancement.GlobalRandomBookProgress}, and only ever grows; the
 * one thing that clears it is the Video Tools profile reset.
 *
 * <p>An id whose recipe no longer exists stays in the file, so it comes back if the recipe does.</p>
 */
public final class GlobalRecipesKnown {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE_NAME_SUFFIX = "-recipes.json";

    private record Data(List<ResourceLocation> recipes) {
        static final Codec<Data> CODEC = RecordCodecBuilder.create(in -> in.group(
            ResourceLocation.CODEC.listOf().optionalFieldOf("recipes", List.of()).forGetter(Data::recipes)
        ).apply(in, Data::new));
    }

    /** Each cached player's recipes, as an immutable set replaced whole on every addition. */
    private static final Map<UUID, Set<ResourceLocation>> CACHE = new ConcurrentHashMap<>();
    /** What still has to be written. The first write takes it all, so a burst of unlocks shares it and the rest do nothing. */
    private static final Map<UUID, Set<ResourceLocation>> PENDING = new ConcurrentHashMap<>();

    private GlobalRecipesKnown() {}

    static Path file(UUID uuid) {
        return PlayerDataPaths.dir(PlayerDataPaths.STATS).resolve(uuid + FILE_NAME_SUFFIX);
    }

    /** Every recipe {@code uuid} has unlocked. Reads the file on first use, so it is complete at login. */
    public static Set<ResourceLocation> known(UUID uuid) {
        return CACHE.computeIfAbsent(uuid, k -> load(file(k)));
    }

    /** Whether {@code uuid} has a saved record. */
    public static boolean hasAny(UUID uuid) {
        return Files.isRegularFile(file(uuid));
    }

    /** Add {@code ids} to {@code uuid}'s record, saving in the background if any are new. */
    public static void addAll(UUID uuid, Collection<ResourceLocation> ids) {
        if (known(uuid).containsAll(ids)) return;
        Set<ResourceLocation> grown = CACHE.compute(uuid, (k, old) -> union(old != null ? old : load(file(k)), ids));
        // Merged, not replaced: after a quick relog the queued write may hold unlocks the file didn't have yet.
        PENDING.merge(uuid, grown, GlobalRecipesKnown::union);
        Util.ioPool().execute(() -> writePending(uuid));
    }

    /** Drop the cached copy (logout). Nothing is lost: what isn't written yet is held by its queued write. */
    public static void evict(UUID uuid) {
        CACHE.remove(uuid);
    }

    /** Forget the player's recipes, including any write still queued. @return whether a file was removed */
    public static boolean deleteFor(UUID uuid) throws IOException {
        return delete(uuid, file(uuid));
    }

    static synchronized boolean delete(UUID uuid, Path path) throws IOException {
        PENDING.remove(uuid);
        CACHE.remove(uuid);
        return Files.deleteIfExists(path);
    }

    private static synchronized void writePending(UUID uuid) {
        Set<ResourceLocation> recipes = PENDING.remove(uuid);
        if (recipes != null) save(file(uuid), recipes);
    }

    private static Set<ResourceLocation> union(Collection<ResourceLocation> a, Collection<ResourceLocation> b) {
        Set<ResourceLocation> out = new LinkedHashSet<>(a);
        out.addAll(b);
        return Set.copyOf(out);
    }

    private static Set<ResourceLocation> load(Path path) {
        try {
            Set<ResourceLocation> read = read(path);
            return read != null ? read : Set.of();
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] GlobalRecipesKnown: couldn't read {}: {}", path, e.toString());
            return Set.of();
        }
    }

    /**
     * The recipes in {@code path}: empty when there is no file, {@code null} when what it holds doesn't parse.
     *
     * @throws IOException when the file is there but can't be read
     */
    static Set<ResourceLocation> read(Path path) throws IOException {
        if (!Files.isRegularFile(path)) return Set.of();
        try (Reader reader = Files.newBufferedReader(path)) {
            var result = Data.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader));
            if (result.error().isPresent()) {
                LOGGER.error("[DungeonTrain] GlobalRecipesKnown: parse failed for {}: {}",
                    path, result.error().get().message());
                return null;
            }
            return result.result().map(d -> Set.copyOf(d.recipes())).orElse(Set.of());
        } catch (RuntimeException e) {
            LOGGER.error("[DungeonTrain] GlobalRecipesKnown: couldn't parse {}: {}", path, e.toString());
            return null;
        }
    }

    /**
     * Write {@code recipes} atomically, merged with what is on disk so a write never shrinks the file. A file
     * that doesn't parse is moved aside first; one that can't be read or moved is left alone.
     */
    static synchronized void save(Path path, Set<ResourceLocation> recipes) {
        try {
            Set<ResourceLocation> onDisk = read(path);
            if (onDisk == null) {
                Path aside = path.resolveSibling(path.getFileName() + ".unreadable-" + System.currentTimeMillis());
                Files.move(path, aside);
                LOGGER.error("[DungeonTrain] GlobalRecipesKnown: kept unreadable {} as {}", path, aside);
                onDisk = Set.of();
            }
            List<ResourceLocation> merged = union(onDisk, recipes).stream().sorted().toList();
            String json = Data.CODEC.encodeStart(JsonOps.INSTANCE, new Data(merged)).getOrThrow().toString();
            write(path, json);
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[DungeonTrain] GlobalRecipesKnown: couldn't save {}: {}", path, e.toString());
        }
    }

    private static void write(Path path, String json) throws IOException {
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        Files.createDirectories(path.getParent());
        try (Writer writer = Files.newBufferedWriter(tmp)) {
            writer.write(json);
        }
        try {
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicFailed) {
            Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
