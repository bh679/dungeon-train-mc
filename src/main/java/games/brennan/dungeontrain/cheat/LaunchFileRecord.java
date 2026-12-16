package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.DtModVerifyBridge;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforgespi.locating.IModFile;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * What each mod file on disk looked like when the game loaded it. {@link UnverifiedFileRecheck} reads a file
 * again only to correct a bad read of the code that is running, so the file must still be that same one: same
 * size, modified time and (where the system has one) file identity. A file this class knows nothing about is
 * not read again.
 *
 * <p>A file that changed around a read is distrusted until the game restarts ({@link #settle}): its fresh
 * hash says nothing about the code in memory.</p>
 */
public final class LaunchFileRecord {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** {@code key} is empty where the file system gives files no identity (Windows). */
    private record Stamp(Path path, long size, long modified, String key) {}

    /** By file name, as {@link ModFileFingerprint} names files. */
    private static final Map<String, Stamp> AT_LAUNCH = new ConcurrentHashMap<>();
    private static final Set<String> DISTRUSTED = ConcurrentHashMap.newKeySet();

    private LaunchFileRecord() {}

    /** Note every loaded mod file and every jar in the mods folder. Once, as early as DT's code runs. No-throw. */
    public static void takeAtLaunch() {
        try {
            for (var info : ModList.get().getModFiles()) take(info.getFile());
            // Shells that only carry other mods are not in the mod list.
            try (Stream<Path> files = Files.list(FMLPaths.MODSDIR.get())) {
                take(files.filter(p -> p.getFileName().toString().endsWith(".jar")).toList());
            }
        } catch (Throwable t) {
            warn(t);
        }
    }

    /** One odd file must not cost the others their record. */
    private static void take(IModFile file) {
        try {
            take(List.of(DtModVerifyBridge.outermostPath(file)));
        } catch (Throwable t) {
            warn(t);
        }
    }

    private static void warn(Throwable t) {
        LOGGER.warn("[DungeonTrain] Could not note every mod file at launch; unnoted ones are not read again: {}", t.toString());
    }

    /** Of the files the engine scanned, those with no record: should be none. For {@code /dungeontrain debug hack-check}. */
    public static List<String> unnoted() {
        return DtModVerifyBridge.current(0).stream().map(ModFileFingerprint::fileName)
            .filter(name -> !AT_LAUNCH.containsKey(name)).toList();
    }

    /** Note {@code jars} as they are now; the first file of a name counts. */
    static void take(Collection<Path> jars) {
        for (Path jar : jars) {
            if (jar == null || jar.getFileName() == null) continue;
            Stamp stamp = stamp(jar);
            if (stamp != null) AT_LAUNCH.putIfAbsent(jar.getFileName().toString(), stamp);
        }
    }

    /** Is this file, and the jar it was generated from, still the one the game loaded? */
    static boolean unchanged(ModFileFingerprint f) {
        return unchanged(f.fileName()) && (f.carrierName() == null || unchanged(f.carrierName()));
    }

    private static boolean unchanged(String fileName) {
        if (DISTRUSTED.contains(fileName)) return false;
        Stamp then = AT_LAUNCH.get(fileName);
        return then != null && then.equals(stamp(then.path()));
    }

    /**
     * After the files named {@code reRead} were read again: distrust those no longer {@link #unchanged}, and
     * give back {@code files} without them.
     */
    static List<ModFileFingerprint> settle(Collection<String> reRead, List<ModFileFingerprint> files) {
        for (ModFileFingerprint f : files) {
            if (!reRead.contains(f.fileName()) || unchanged(f)) continue;
            DISTRUSTED.add(f.fileName());
            LOGGER.info("[DungeonTrain] {} is not the file the game loaded; it stays unverified until a restart", f.fileName());
        }
        return files.stream().filter(f -> !isDistrusted(f.fileName())).toList();
    }

    /** Did this file change around a read since launch? */
    static boolean isDistrusted(String fileName) {
        return DISTRUSTED.contains(fileName);
    }

    /** The file as it is now, or null when it can't be read. */
    private static Stamp stamp(Path path) {
        try {
            BasicFileAttributes a = Files.readAttributes(path, BasicFileAttributes.class);
            return new Stamp(path, a.size(), a.lastModifiedTime().toMillis(), a.fileKey() == null ? "" : a.fileKey().toString());
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            return null;
        }
    }

    static void resetForTest() {
        AT_LAUNCH.clear();
        DISTRUSTED.clear();
    }
}
