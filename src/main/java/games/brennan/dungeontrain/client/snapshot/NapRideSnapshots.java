package games.brennan.dungeontrain.client.snapshot;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * A life's ride photos carried through a nap. Leaving a world clears the gallery and its run folder,
 * and a nap leaves the world, so the woken life's death screen only showed photos taken since waking.
 *
 * <p>When the napped run is left ({@code DeathScreenLayoutHandler#leaveNappedRun}), {@link #stash}
 * copies every photo with an {@code index.json} into
 * {@code <gameDir>/dungeontrain/nap-ride-snapshots/<levelId>/}. When the woken world tells the client
 * which world it woke from ({@code NapWokePacket}), {@link #adopt} puts them back in the gallery ahead
 * of the new photos and deletes the folder. Folders no wake asked for are dropped after
 * {@link NapRideIndex#MAX_AGE_MS}, or beyond the newest {@link NapRideIndex#MAX_FOLDERS}.</p>
 *
 * <p>A crashed run uses the same folders. Its photos are still in the run folder at the next title
 * screen, where {@link #keepCrashed} sets them aside. They come back through {@link #adopt}: on the
 * nap's wake when the crash became a nap, or on joining the same world again when it was reopened.</p>
 *
 * <p>Client main thread. Every failure only logs: the worst case is the photos staying behind.</p>
 */
public final class NapRideSnapshots {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String INDEX = NapRideIndex.FILE;

    private NapRideSnapshots() {}

    /** Keep this run's ride photos for the life that wakes from the nap of {@code levelId}. */
    public static void stash(String levelId) {
        Path root = root();
        if (root == null || !NapRideIndex.isSafeFolder(levelId)) return;
        prune(root);
        List<RideSnapshot> shots = RideSnapshotGallery.all();
        if (shots.isEmpty()) return;
        Path dir = root.resolve(levelId);
        try {
            deleteTree(dir);
            Files.createDirectories(dir);
            List<NapRideIndex.Entry> entries = new ArrayList<>();
            for (RideSnapshot shot : shots) {
                if (!shot.isFlushed() && !shot.flush()) continue;
                String name = NapRideIndex.fileName(entries.size());
                Files.copy(shot.diskPath(), dir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
                entries.add(NapRideIndex.Entry.of(name, shot));
            }
            Files.writeString(dir.resolve(INDEX), NapRideIndex.toJson(entries), StandardCharsets.UTF_8);
            LOGGER.info("[DungeonTrain] Nap: {} ride photo(s) kept for the next life", entries.size());
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Nap: ride photos not kept", e);
        }
    }

    /**
     * The run found crashed at the title screen, until a world is joined or it is forgotten. Held here
     * because opening a world fires a logout first, which clears the crash record before the join.
     */
    private static String crashedRun;

    /** The last session crashed in {@code levelId}: set its photos aside before the next world join wipes them. */
    public static void keepCrashed(String levelId) {
        crashedRun = levelId;
        Path root = root();
        Path runDir = RideSnapshotDisk.runDir();
        if (root == null || runDir == null) return;
        prune(root);
        if (setAside(runDir, root, levelId)) {
            LOGGER.info("[DungeonTrain] Crash recovery: ride photos of '{}' kept.", levelId);
        }
    }

    /**
     * Move {@code runDir} to {@code root/levelId} when its list names that world; whether it did. A
     * folder already there is only replaced by a run folder that has photos: a crash before they were
     * restored leaves them there, and the run folder without a list.
     */
    static boolean setAside(Path runDir, Path root, String levelId) {
        Path index = runDir.resolve(INDEX);
        if (!NapRideIndex.isSafeFolder(levelId) || !Files.isRegularFile(index)) return false;
        try {
            if (!NapRideIndex.isFor(Files.readString(index, StandardCharsets.UTF_8), levelId)) return false;
            Path dir = root.resolve(levelId);
            Files.createDirectories(root);
            deleteTree(dir);
            Files.move(runDir, dir);
            return true;
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Crash recovery: ride photos of '{}' not kept", levelId, e);
            return false;
        }
    }

    /** A world was joined ({@code levelId}, null on a server): the crashed run's photos return if this is that run. */
    public static void adoptCrashed(String levelId) {
        if (takeCrashed(levelId)) adopt(levelId);
    }

    /** Whether {@code levelId} is the crashed run. Asked once: after any join, it no longer is. */
    static boolean takeCrashed(String levelId) {
        boolean same = levelId != null && levelId.equals(crashedRun);
        crashedRun = null;
        return same;
    }

    /** Forget the photos kept for {@code levelId}: its run will not be reopened. */
    public static void forget(String levelId) {
        crashedRun = null;
        Path root = root();
        if (root != null && NapRideIndex.isSafeFolder(levelId)) deleteTree(root.resolve(levelId));
    }

    /** The ride photos kept for {@code levelId} (before its nap, or before a crash), back in the gallery. */
    public static void adopt(String levelId) {
        Path root = root();
        if (root == null || !NapRideIndex.isSafeFolder(levelId)) return;
        Path dir = root.resolve(levelId);
        Path index = dir.resolve(INDEX);
        if (!Files.isRegularFile(index)) return;
        try {
            List<RideSnapshot> carried = new ArrayList<>();
            for (NapRideIndex.Entry e : NapRideIndex.fromJson(Files.readString(index, StandardCharsets.UTF_8))) {
                Path source = dir.resolve(e.file());
                if (!Files.isRegularFile(source)) continue;
                Path adopted = RideSnapshotDisk.adopt(source);
                if (adopted == null) continue;
                carried.add(RideSnapshot.onDisk(adopted, e.snapshotTag(), e.meta(), e.width(), e.height(), 0L));
            }
            // Only once the run's own list names them: a crash in between must still find them somewhere.
            if (RideSnapshotGallery.addCarried(carried)) deleteTree(dir);
            LOGGER.info("[DungeonTrain] {} ride photo(s) carried into this life", carried.size());
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Ride photos not carried", e);
        }
    }

    private static Path root() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.gameDirectory == null) return null;
        return mc.gameDirectory.toPath().resolve("dungeontrain").resolve("nap-ride-snapshots");
    }

    /** Drop folders no wake will come for (see {@link NapRideIndex#toPrune}). */
    private static void prune(Path root) {
        if (!Files.isDirectory(root)) return;
        try (Stream<Path> dirs = Files.list(root)) {
            List<NapRideIndex.Folder> folders = new ArrayList<>();
            for (Path d : dirs.filter(Files::isDirectory).toList()) {
                folders.add(new NapRideIndex.Folder(d.getFileName().toString(), Files.getLastModifiedTime(d).toMillis()));
            }
            for (String name : NapRideIndex.toPrune(folders, System.currentTimeMillis())) deleteTree(root.resolve(name));
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Nap: old ride photo folders not pruned", e);
        }
    }

    private static void deleteTree(Path dir) {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (Exception ignored) {
                    // a leftover file is pruned with its folder later
                }
            });
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Nap: ride photo folder {} not removed", dir, e);
        }
    }
}
