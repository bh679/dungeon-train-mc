package games.brennan.dungeontrain.discord;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/**
 * The data packs a world has on beyond vanilla's and the ones inside mod jars, for
 * {@link WorldInfoReporter}. Report only: nothing here changes a run or puts it in Free Play.
 *
 * <p>Pack names are read at join, from the server's own list. What a pack in the world's
 * {@code datapacks} folder contains, and its hash, means reading the file, so that runs on a
 * background thread from server start. A join that beats it reports names alone.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class DataPackReport {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Vanilla's id prefix for a pack found in the world's datapacks folder. */
    private static final String FOLDER_PREFIX = "file/";
    private static final String MOD_PREFIX = "mod/";
    private static final String VANILLA = "vanilla";
    /** NeoForge's parent of every {@code mod/} pack. */
    private static final String MOD_PARENT = "mod_data";

    private static final int MAX_PACKS = 50;
    private static final long MAX_HASH_BYTES = 64L * 1024 * 1024;
    private static final int MAX_ENTRIES = 50_000;
    /** {@code overlay/data/namespace/kind}: the deepest level a content folder sits at. */
    private static final int MAX_DEPTH = 4;

    /** What reading the file found. {@code sha1} is null for a folder pack or an oversized zip. */
    record Details(String sha1, List<String> kinds) {}

    /** One pack as reported. {@code details} is null when unknown. */
    record PackEntry(String id, boolean added, Details details) {}

    /** This server run's findings, by pack id. Replaced, never reused, so a late scan of a closed world is dropped. */
    private static volatile Map<String, Details> scanned = Map.of();

    private DataPackReport() {}

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        try {
            Path folder = event.getServer().getWorldPath(LevelResource.DATAPACK_DIR);
            List<String> ids = enabled(event.getServer()).stream()
                .filter(PackEntry::added).map(PackEntry::id).filter(id -> id.startsWith(FOLDER_PREFIX)).toList();
            Map<String, Details> results = new ConcurrentHashMap<>();
            scanned = results;
            if (!ids.isEmpty()) Util.ioPool().execute(() -> scan(folder, ids, results));
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] data pack scan could not start: {}", t.toString());
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        scanned = Map.of();
    }

    /** The packs to report for this server, or null when they can't be read ("unknown", not "none"). */
    static List<PackEntry> collect(MinecraftServer server) {
        try {
            Map<String, Details> found = scanned;
            return enabled(server).stream().map(p -> new PackEntry(p.id(), p.added(), found.get(p.id()))).toList();
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] data packs could not be read: {}", t.toString());
            return null;
        }
    }

    private static List<PackEntry> enabled(MinecraftServer server) {
        List<PackEntry> out = new ArrayList<>();
        for (Pack pack : server.getPackRepository().getSelectedPacks()) {
            if (isReported(pack.getId())) {
                out.add(new PackEntry(pack.getId(), pack.getPackSource() == PackSource.WORLD, null));
            }
        }
        // Added packs first, so the cap can never hide one behind mod-supplied packs; then a stable
        // order, because the relay compares this list with the player's previous one.
        out.sort(Comparator.comparing(PackEntry::added).reversed().thenComparing(PackEntry::id));
        return out.size() > MAX_PACKS ? List.copyOf(out.subList(0, MAX_PACKS)) : List.copyOf(out);
    }

    /** Everything but vanilla's own pack and the ones that live inside mod jars, which the mod list covers. */
    static boolean isReported(String id) {
        return !id.equals(VANILLA) && !id.equals(MOD_PARENT) && !id.startsWith(MOD_PREFIX);
    }

    private static void scan(Path folder, List<String> ids, Map<String, Details> results) {
        for (String id : ids) {
            read(folder.resolve(id.substring(FOLDER_PREFIX.length()))).ifPresent(d -> results.put(id, d));
        }
    }

    /** Hash and classify one pack file or folder. Empty, and logged, when it can't be read. */
    static Optional<Details> read(Path pack) {
        try {
            return Optional.of(Files.isDirectory(pack)
                ? new Details(null, folderKinds(pack))
                : new Details(Files.size(pack) <= MAX_HASH_BYTES ? sha1(pack) : null, zipKinds(pack)));
        } catch (IOException | RuntimeException | NoSuchAlgorithmException e) {
            LOGGER.warn("[DungeonTrain] data pack could not be scanned: {}", e.toString());
            return Optional.empty();
        }
    }

    private static List<String> zipKinds(Path zip) throws IOException {
        try (ZipFile file = new ZipFile(zip.toFile())) {
            return kinds(file.stream().limit(MAX_ENTRIES).map(entry -> entry.getName()));
        }
    }

    private static List<String> folderKinds(Path folder) throws IOException {
        // A trailing slash marks folders, as zip entries do, so a loose file is never taken for a kind.
        try (Stream<Path> walk = Files.walk(folder, MAX_DEPTH)) {
            return kinds(walk.limit(MAX_ENTRIES).map(p -> folder.relativize(p).toString().replace('\\', '/')
                + (Files.isDirectory(p) ? "/" : "")));
        }
    }

    /**
     * The content folders ({@code function}, {@code loot_table}, {@code recipe}…) among these paths:
     * the segment after {@code data/<namespace>/}, at the root or inside one overlay folder.
     */
    static List<String> kinds(Stream<String> paths) {
        TreeSet<String> out = new TreeSet<>();
        paths.forEach(path -> {
            String[] parts = path.split("/", -1);
            int data = "data".equals(parts[0]) ? 0 : parts.length > 1 && "data".equals(parts[1]) ? 1 : -1;
            // Needs something after the kind (even the empty end of "kind/"), or it is a file, not a folder.
            if (data >= 0 && parts.length > data + 3 && !parts[data + 2].isEmpty()) out.add(parts[data + 2]);
        });
        return List.copyOf(out);
    }

    private static String sha1(Path file) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
