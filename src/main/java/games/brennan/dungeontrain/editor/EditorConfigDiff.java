package games.brennan.dungeontrain.editor;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Snapshot / diff / restore over the editor's authored config tree — the
 * mechanism behind undoing <b>menu</b> changes: weights, stage links and gates,
 * loot tables, contents allow-lists, part assignments, group references.
 *
 * <p><b>Why files rather than per-op inverses.</b> That state is spread across
 * some twenty stores ({@code CarriageWeights}, {@link StageStore},
 * {@link LootPrefabStore}, {@link ContainerContentsStore}, the allow-lists, the
 * group stores…). Teaching each operation to invert itself is a surface that
 * grows with every menu row added. But all of them persist into one small, flat
 * tree of JSON under the active package's write directory — a few dozen
 * kilobytes. Snapshotting that tree around an operation covers every store at
 * once, with no per-store knowledge, and covers menu rows added later on the day
 * they land.</p>
 *
 * <p><b>What this deliberately does not cover.</b> Edits that mutate a cached
 * object and defer their write to {@code /dt save} — block-variant sidecars,
 * chiefly — never touch a file at edit time, so a file diff sees nothing for
 * them. Those are captured in memory instead, by
 * {@link EditorEditRecorder#notePendingSidecar}. The two mechanisms are
 * complementary and both feed the same {@link EditorEditHistory.Step}.</p>
 *
 * <p>Scans run once per user-driven action — a command or a menu click — never
 * on a tick loop.</p>
 */
public final class EditorConfigDiff {

    private static final Logger LOGGER = LogUtils.getLogger();

    private EditorConfigDiff() {}

    /**
     * Every regular file under the editor's active write directory, keyed by
     * path relative to that root, valued by contents.
     *
     * <p>Returns an empty map if the root does not exist yet (a fresh install
     * that has authored nothing) — which diffs correctly against a later scan
     * that finds files, so a first-ever save is still undoable.</p>
     */
    public static Map<String, String> scan() {
        Path root = UserContentPaths.activeWriteDir();
        Map<String, String> out = scan(root);
        out.putAll(scanOutside(root, outsideFiles()));
        return out;
    }

    /**
     * Weight files the editor writes <b>outside</b> the active write directory, so a weight
     * change made there is undoable too:
     * <ul>
     *   <li>the carriage {@code weights.json}, which {@code CarriageWeights} keeps under
     *       {@link UserContentPaths#root()} whichever package is active; and</li>
     *   <li>in a dev checkout, the shipped {@code weights.json} / {@code tunnels/groups.json}
     *       files under {@code src/main/resources}, which every weight store also writes so an
     *       in-game tweak ships. Without them Cmd+Z put the install's copy back and left the
     *       shipped one changed.</li>
     * </ul>
     * Found by file name, not by a list of stores, so a weight store added later is covered.
     */
    static List<Path> outsideFiles() {
        List<Path> out = new ArrayList<>();
        out.add(games.brennan.dungeontrain.train.CarriageWeights.configPath());
        Path data = sourceDataDirOrNull();
        if (data != null) {
            try (Stream<Path> walk = Files.walk(data)) {
                walk.filter(EditorConfigDiff::isShippedWeightFile).forEach(out::add);
            } catch (IOException | UncheckedIOException e) {
                LOGGER.warn("[DungeonTrain] EditorConfigDiff: scan of {} failed — shipped weight "
                    + "changes in this action will not be undoable: {}", data, e.toString());
            }
        }
        return out;
    }

    private static boolean isShippedWeightFile(Path file) {
        Path name = file.getFileName();
        if (name == null || !Files.isRegularFile(file)) return false;
        String n = name.toString();
        return n.equals(WEIGHTS_FILE) || n.equals(TUNNEL_GROUPS_FILE) || n.equals(LAYOUT_WEIGHTS_FILE);
    }

    /** {@code src/main/resources/data/dungeontrain} in a writable dev checkout, else null. */
    @Nullable
    private static Path sourceDataDirOrNull() {
        Path gameDir = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get();
        Path projectRoot = gameDir == null ? null : gameDir.toAbsolutePath().getParent();
        if (projectRoot == null) return null;
        Path resources = projectRoot.resolve("src/main/resources");
        if (!Files.isDirectory(resources) || !Files.isWritable(resources)) return null;
        Path data = resources.resolve("data/dungeontrain");
        return Files.isDirectory(data) ? data : null;
    }

    /**
     * The {@code files} not already under {@code root}, keyed by absolute path. An absolute key
     * still works everywhere a relative one does: {@code root.resolve(absolute)} is the absolute
     * path itself, so {@link #read} and {@link #restore} need no second form. A file that does
     * not exist yet is simply absent, so its creation diffs as "was null" and undo deletes it.
     */
    static Map<String, String> scanOutside(Path root, List<Path> files) {
        Map<String, String> out = new HashMap<>();
        Path normRoot = root.toAbsolutePath().normalize();
        for (Path f : files) {
            if (f == null) continue;
            Path abs = f.toAbsolutePath().normalize();
            if (abs.startsWith(normRoot) || !Files.isRegularFile(abs)) continue;
            try {
                out.put(abs.toString(), Files.readString(abs, StandardCharsets.UTF_8));
            } catch (IOException e) {
                LOGGER.debug("[DungeonTrain] EditorConfigDiff: skipping unreadable {}: {}", abs, e.toString());
            }
        }
        return out;
    }

    private static final String WEIGHTS_FILE = "weights.json";
    private static final String TUNNEL_GROUPS_FILE = "groups.json";
    private static final String LAYOUT_WEIGHTS_FILE = "layout-weights.json";

    /** Re-read every store that holds a weight, so an undone weight shows at once. */
    private static void reloadWeightStores() {
        games.brennan.dungeontrain.train.CarriageWeights.reload();
        games.brennan.dungeontrain.train.CarriageContentsWeights.reload();
        games.brennan.dungeontrain.train.WholeWeights.reload();
        games.brennan.dungeontrain.train.LayoutWeights.reload();
        games.brennan.dungeontrain.track.variant.TrackVariantWeights.reload();
        games.brennan.dungeontrain.tunnel.TunnelGroupStore.reload();
    }

    /** Testable form of {@link #scan()} — same contract, explicit root. */
    public static Map<String, String> scan(Path root) {
        Map<String, String> out = new HashMap<>();
        if (!Files.isDirectory(root)) return out;
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile).forEach(file -> {
                try {
                    out.put(relative(root, file), Files.readString(file, StandardCharsets.UTF_8));
                } catch (IOException e) {
                    // A binary template (.nbt) is not readable as UTF-8 text and
                    // is not menu state, so skipping it is correct rather than
                    // merely tolerable — geometry is covered by the block-cell
                    // path instead.
                    LOGGER.debug("[DungeonTrain] EditorConfigDiff: skipping unreadable {}: {}",
                        file, e.toString());
                }
            });
        } catch (IOException | UncheckedIOException e) {
            LOGGER.warn("[DungeonTrain] EditorConfigDiff: scan of {} failed — menu changes in this "
                + "action will not be undoable: {}", root, e.toString());
        }
        return out;
    }

    /**
     * Files that differ between two scans, as history snapshots. A path present
     * in only one side is recorded with {@code null} on the other, so undoing a
     * file's creation deletes it rather than leaving an empty document behind.
     */
    public static List<EditorEditHistory.FileSnapshot> diff(Map<String, String> before,
                                                            Map<String, String> after) {
        Set<String> paths = new HashSet<>(before.keySet());
        paths.addAll(after.keySet());
        List<EditorEditHistory.FileSnapshot> out = new ArrayList<>();
        for (String path : paths) {
            String b = before.get(path);
            String a = after.get(path);
            if (b == null ? a == null : b.equals(a)) continue;
            out.add(new EditorEditHistory.FileSnapshot(path, b, a));
        }
        return out;
    }

    /** The current text of {@code relPath} under the active write directory; null when absent. */
    @javax.annotation.Nullable
    public static String read(String relPath) {
        return read(UserContentPaths.activeWriteDir(), relPath);
    }

    /**
     * Testable form of {@link #read(String)}. An unreadable file answers a marker no snapshot can
     * equal, so a step over it reads as stale rather than as "matches".
     */
    @javax.annotation.Nullable
    static String read(Path root, String relPath) {
        Path file = root.resolve(relPath);
        if (!Files.isRegularFile(file)) return null;
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] EditorConfigDiff: cannot read {} for an undo check: {}",
                relPath, e.toString());
            return "<unreadable file>";
        }
    }

    /**
     * Put one file back to {@code json} — writing it, or deleting it when
     * {@code json} is null — and drop the cache of whichever store owns it.
     *
     * @return false when the write failed; the caller reports a partial undo.
     */
    public static boolean restore(EditorEditHistory.FileSnapshot snapshot) {
        boolean ok = restore(UserContentPaths.activeWriteDir(), snapshot);
        if (ok) invalidateFor(snapshot.relPath());
        return ok;
    }

    /**
     * The file half of {@link #restore(EditorEditHistory.FileSnapshot)}, against
     * an explicit root and with <b>no</b> cache invalidation.
     *
     * <p>Split out so it can be unit-tested: invalidation reaches into live
     * static stores — {@code CarriageWeights.reload()} and friends — and firing
     * that from a test loads real config into shared state that other suites
     * then read. Callers in production want
     * {@link #restore(EditorEditHistory.FileSnapshot)}, which does both.</p>
     */
    static boolean restore(Path root, EditorEditHistory.FileSnapshot snapshot) {
        Path file = root.resolve(snapshot.relPath());
        try {
            if (snapshot.beforeJson() == null) {
                Files.deleteIfExists(file);
            } else {
                Files.createDirectories(file.getParent());
                Files.writeString(file, snapshot.beforeJson(), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] EditorConfigDiff: restore of {} failed: {}",
                snapshot.relPath(), e.toString());
            return false;
        }
        return true;
    }

    /**
     * Drop the in-memory cache of the store that owns {@code relPath}, so the
     * next read comes from the file just restored.
     *
     * <p>Targeted rather than a blanket {@code TemplateStores.reloadCachesOnly()}:
     * that is the package-switch path — it re-runs the content importer, reloads
     * every registry, discards unsaved in-memory edits held in other stores, and
     * clears the undo history itself, which would strand an undo half-way
     * through.</p>
     *
     * <p>An unrecognised path clears the common editor caches and logs, so a
     * store added later degrades to "slightly heavy-handed" rather than "stale
     * state after undo".</p>
     */
    private static void invalidateFor(String relPath) {
        String path = relPath.replace('\\', '/');

        String fileName = path.substring(path.lastIndexOf('/') + 1);
        if (Path.of(relPath).isAbsolute() || fileName.equals(WEIGHTS_FILE)
            || fileName.equals(LAYOUT_WEIGHTS_FILE) || path.equals("tunnels/" + TUNNEL_GROUPS_FILE)) {
            // Every weights file — root, whole rooms/halves/groups, tracks, a shipped copy — is
            // read by one of these stores. Re-reading all of them is cheap and this is one undo;
            // a narrower rule missed whole-room weights, which kept the undone value in memory.
            reloadWeightStores();
            return;
        }
        if (path.equals("stages.json")) {
            StageStore.reload();
            return;
        }
        if (path.startsWith("prefabs/loot/")) {
            LootPrefabStore.reload();
            return;
        }
        if (path.startsWith("containers/")) {
            ContainerContentsStore.clearCache();
            return;
        }
        if (path.endsWith(".group.json")) {
            TrackVariantGroupStore.clearCache();
            return;
        }
        if (path.endsWith(".parts.json")) {
            CarriageVariantPartsStore.clearCache();
            return;
        }
        if (path.endsWith(".contents.json")) {
            CarriageVariantContentsAllowStore.clearCache();
            PortalRoomContentsAllowStore.clearCache();
            return;
        }
        if (path.startsWith("contents/")) {
            CarriageContentsStore.clearCache();
            CarriageContentsVariantBlocks.clearCache();
            return;
        }
        if (path.startsWith("portals/") || path.startsWith("tracks/") || path.startsWith("pillars/")
            || path.startsWith("tunnels/")) {
            games.brennan.dungeontrain.track.variant.TrackVariantStore.clearCache();
            games.brennan.dungeontrain.track.variant.TrackVariantBlocks.clearCache();
            return;
        }
        if (path.startsWith("templates/")) {
            CarriageTemplateStore.clearCache();
            CarriageVariantBlocks.clearCache();
            CarriagePartTemplateStore.clearCache();
            CarriagePartVariantBlocks.clearCache();
            return;
        }

        LOGGER.info("[DungeonTrain] EditorConfigDiff: no cache rule for '{}' — clearing the common "
            + "editor caches. Add a rule if this path is a new store.", path);
        clearCommonCaches();
    }

    /** The fallback sweep — every editor cache that reads from the config tree. */
    private static void clearCommonCaches() {
        CarriageTemplateStore.clearCache();
        CarriageContentsStore.clearCache();
        CarriageVariantBlocks.clearCache();
        CarriageVariantPartsStore.clearCache();
        CarriageVariantContentsAllowStore.clearCache();
        CarriagePartTemplateStore.clearCache();
        CarriagePartVariantBlocks.clearCache();
        CarriageContentsVariantBlocks.clearCache();
        PillarTemplateStore.clearCache();
        ContainerContentsStore.clearCache();
        TrackVariantGroupStore.clearCache();
        PortalRoomContentsAllowStore.clearCache();
        games.brennan.dungeontrain.track.variant.TrackVariantStore.clearCache();
        games.brennan.dungeontrain.track.variant.TrackVariantBlocks.clearCache();
    }

    /** Forward-slash relative path, so keys are stable across platforms. */
    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }
}
