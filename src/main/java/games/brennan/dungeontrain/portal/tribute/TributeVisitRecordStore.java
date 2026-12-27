package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The {@link TributeVisitRecord} of each visit that has not ended cleanly:
 * {@code <gameDir>/dungeontrain/tribute-visits/<uuid>.<key>.nbt}. Outside the world, which a
 * singleplayer death throws away.
 *
 * <p>A record that was put back is kept as {@code .restored} only until the world it came from is gone,
 * so that world is never reopened with a second copy of the items. One that cannot be used is moved to
 * {@code .unused} and never deleted. One in the way of a later visit's own record is {@code .waiting} (a room
 * alone) or {@code .<id>.visit.waiting} (a whole visit) until that record is gone ({@link #makeWay}).</p>
 */
public final class TributeVisitRecordStore {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SUB_DIR = "tribute-visits";
    private static final String SUFFIX = ".nbt";
    private static final String RESTORED = ".restored";
    private static final String UNUSED = ".unused";
    private static final String WAITING = ".waiting";
    private static final String VISIT_WAITING = ".visit" + WAITING;
    /** The wait before each further try to open a file that is out of reach. Short: the server thread may be waiting. */
    private static final long[] READ_PAUSES_MS = {20, 50};

    /**
     * What a record's file turned out to be. {@code OUT_OF_REACH}: it is there and can't be opened right now, which
     * says nothing about what is in it. {@code DAMAGED}: it opens, and holds no record this build reads.
     */
    enum State { NONE, FOUND, DAMAGED, OUT_OF_REACH }

    /** @param record null unless {@code FOUND} */
    record Look(State state, @Nullable TributeVisitRecord record) {
        private static final Look NONE = new Look(State.NONE, null);
        private static final Look DAMAGED = new Look(State.DAMAGED, null);
        private static final Look OUT_OF_REACH = new Look(State.OUT_OF_REACH, null);

        Optional<TributeVisitRecord> found() {
            return Optional.ofNullable(record);
        }

        boolean outOfReach() {
            return state == State.OUT_OF_REACH;
        }
    }

    public static final TributeVisitRecordStore DEFAULT = new TributeVisitRecordStore(null);

    @Nullable private final Path fixedDir;

    /** @param dir the folder to use, or null for the player-data one; a test passes a temp dir. */
    TributeVisitRecordStore(@Nullable Path dir) {
        this.fixedDir = dir;
    }

    private Path dir() {
        return fixedDir != null ? fixedDir : PlayerDataPaths.dir(SUB_DIR);
    }

    private Path file(UUID player, String key) {
        return dir().resolve(player + "." + key + SUFFIX);
    }

    /**
     * Write {@code record} now, on the calling thread: the Ender Chest's own file is written next, and must
     * never get ahead of this one. Atomic, so a crash mid-write leaves the record before it.
     */
    boolean write(TributeVisitRecord record) {
        return TributeRoomKeys.isKey(record.key()) && write(file(record.player(), record.key()), record);
    }

    private static boolean write(Path file, TributeVisitRecord record) {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            NbtIo.writeCompressed(record.tag(), tmp);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] tribute visit: could not write {}: {}", file, e.toString());
            return false;
        }
    }

    /** Whether {@code player} has any record waiting. */
    boolean hasAny(UUID player) {
        return list().stream().anyMatch(f -> name(f).startsWith(player + ".") && name(f).endsWith(SUFFIX));
    }

    /** Whether {@code player} has a record under {@code key} waiting to be put back. */
    boolean has(UUID player, String key) {
        return Files.isRegularFile(file(player, key));
    }

    /**
     * Every key {@code player} has a record of a room alone under ({@link TributeVisitRecord#roomOnly()}):
     * not only their current one, since a room is filed under the key its visit began with.
     */
    List<String> roomOnlyKeys(UUID player) {
        String prefix = player + ".";
        return list().stream().map(TributeVisitRecordStore::name)
            .filter(n -> n.startsWith(prefix) && n.endsWith(SUFFIX))
            .map(n -> n.substring(prefix.length(), n.length() - SUFFIX.length()))
            .filter(TributeRoomKeys::isKey)
            .filter(key -> readFile(file(player, key)).filter(r -> r.player().equals(player) && r.roomOnly()).isPresent())
            .sorted().toList();
    }

    /** Whether a record, waiting (whichever way) or already put back, holds what {@code player} carried in {@code world}. */
    boolean holdsItemsFrom(UUID player, String world) {
        return list().stream().filter(TributeVisitRecordStore::holdsVisit)
            .flatMap(f -> readFile(f).stream())
            .anyMatch(r -> r.player().equals(player) && r.visit().world().equals(world));
    }

    /** {@code player}'s record under {@code key}. See {@link #look}. */
    Optional<TributeVisitRecord> read(UUID player, String key) {
        return look(player, key).found();
    }

    /** What {@code player} has under {@code key}. A damaged one is moved aside; one that is out of reach is left alone. */
    Look look(UUID player, String key) {
        Path file = file(player, key);
        if (!TributeRoomKeys.isKey(key) || !Files.isRegularFile(file)) return Look.NONE;
        Look look = lookAt(file);
        if (look.state() == State.FOUND && !(look.record().player().equals(player) && look.record().key().equals(key))) look = Look.DAMAGED;
        if (look.state() == State.DAMAGED) setAside(player, key, "it does not read");
        return look;
    }

    /** The files that may hold what someone carried in a visit. */
    private static boolean holdsVisit(Path file) {
        return name(file).endsWith(SUFFIX) || name(file).endsWith(RESTORED) || name(file).endsWith(VISIT_WAITING);
    }

    /** The visit ended cleanly: nothing is left to put back. False when the record is still there. */
    boolean delete(UUID player, String key) {
        try {
            Files.deleteIfExists(file(player, key));
            return true;
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] tribute visit: could not delete {}: {}", file(player, key), e.toString());
            return false;
        }
    }

    /** {@code record} was put back into another world. False when it could not be marked so. */
    boolean markRestored(TributeVisitRecord record) {
        Path file = file(record.player(), record.key());
        try {
            if (record.visit().levelId().isEmpty()) Files.deleteIfExists(file);
            else Files.move(file, dir().resolve(record.id() + RESTORED), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] tribute visit: could not mark {} as restored: {}", file, e.toString());
            return false;
        }
    }

    /**
     * {@code next} is about to be its visit's first record under its key. Anything of another visit still there is
     * moved out of its way, until {@link #bringBack}: a room waiting to be saved, or a whole visit cut short and not
     * put back yet. This visit's own record, stood again after a crash, is left to be replaced: kept as well, it
     * would hold the same items twice.
     *
     * @return false when {@code next} may not be written: what is there can't be read or moved right now
     */
    boolean makeWay(TributeVisitRecord next) {
        UUID player = next.player();
        String key = next.key();
        Look there = look(player, key);
        if (there.outOfReach()) return false;
        // Damaged, it was moved aside; still there, that did not work.
        if (there.state() != State.FOUND) return !has(player, key);
        TributeVisitRecord earlier = there.record();
        if (earlier.sameVisit(next)) return true;
        Path file = file(player, key);
        if (earlier.roomOnly()) {
            Path waiting = dir().resolve(player + "." + key + WAITING);
            if (Files.exists(waiting)) setAside(waiting, player, key, "a later visit's room waits in its place");
            return moveAway(file, waiting);
        }
        // Noted before the move: once moved, nothing says a later visit has been here.
        if (!earlier.waited() && !write(earlier.withWaited(true))) return false;
        return moveAway(file, dir().resolve(player + "." + key + "." + earlier.id() + VISIT_WAITING));
    }

    private static boolean moveAway(Path file, Path waiting) {
        try {
            Files.move(file, waiting);
            LOGGER.info("[DungeonTrain] tribute visit: {} waits as {} while a visit is recorded there", file.getFileName(), waiting.getFileName());
            return true;
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] tribute visit: could not move {} out of a visit's way: {}", file, e.toString());
            return false;
        }
    }

    /**
     * What {@link #makeWay} moved of {@code player}'s waits under its own name again, where nothing is: one a key,
     * rooms first, the others as that one is gone.
     */
    void bringBack(UUID player) {
        String prefix = player + ".";
        List<Path> moved = list().stream().filter(f -> name(f).startsWith(prefix) && name(f).endsWith(WAITING))
            .sorted(Comparator.comparing((Path f) -> name(f).endsWith(VISIT_WAITING)).thenComparing(TributeVisitRecordStore::name))
            .toList();
        for (Path waiting : moved) {
            String key = name(waiting).substring(prefix.length()).split("\\.", 2)[0];
            Path file = file(player, key);
            if (!TributeRoomKeys.isKey(key) || Files.exists(file)) continue;
            try {
                Files.move(waiting, file);
            } catch (IOException e) {
                LOGGER.warn("[DungeonTrain] tribute visit: could not bring {} back: {}", waiting, e.toString());
            }
        }
    }

    /** Keep the record, but never put it back. */
    void setAside(UUID player, String key, String why) {
        setAside(file(player, key), player, key, why);
    }

    private static void setAside(Path file, UUID player, String key, String why) {
        Path to = file.resolveSibling(player + "." + key + "." + System.currentTimeMillis() + UNUSED);
        LOGGER.warn("[DungeonTrain] tribute visit: not restoring {} ({}); kept as {}", file.getFileName(), why, to.getFileName());
        try {
            Files.move(file, to);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] tribute visit: could not move {} aside: {}", file, e.toString());
        }
    }

    /**
     * Keep the room of a whole visit's {@code record} on its own: the rest of it is put back, and the room can't
     * be. Under the visit's own id, so a restore that is run again keeps it once. False when it could not be kept.
     */
    boolean keepRoomAside(TributeVisitRecord record, String why) {
        Path to = dir().resolve(record.player() + "." + record.key() + "." + record.id() + UNUSED);
        boolean kept = write(to, TributeVisitRecord.roomOnly(record.player(), record.key(), record.room()));
        if (kept) LOGGER.warn("[DungeonTrain] tribute visit: the room of {} is not put back ({}); kept as {}", record.id(), why, to.getFileName());
        return kept;
    }

    /**
     * The save folders of singleplayer worlds that crashed mid-visit. What was in the room is in the record
     * (or already put back), so opening one again would hold it all a second time.
     */
    public Set<String> crashedLevelIds() {
        Set<String> out = new HashSet<>();
        for (Path file : list()) {
            if (!holdsVisit(file)) continue;
            readFile(file).map(r -> r.visit().levelId()).filter(id -> !id.isEmpty()).ifPresent(out::add);
        }
        return out;
    }

    /** Drop every {@code .restored} record whose world is no longer under {@code savesDir}. */
    public void forgetGoneWorlds(Path savesDir) {
        for (Path file : list()) {
            if (!name(file).endsWith(RESTORED)) continue;
            String level = readFile(file).map(r -> r.visit().levelId()).orElse("");
            if (level.isEmpty() || Files.exists(savesDir.resolve(level))) continue;
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                LOGGER.warn("[DungeonTrain] tribute visit: could not delete {}: {}", file, e.toString());
            }
        }
    }

    private static Optional<TributeVisitRecord> readFile(Path file) {
        return lookAt(file).found();
    }

    /** {@code file} as it reads; one that is out of reach is tried a few times. */
    private static Look lookAt(Path file) {
        for (int tries = 0; ; tries++) {
            try {
                TributeVisitRecord record = TributeVisitRecord.decode(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
                return record == null ? Look.DAMAGED : new Look(State.FOUND, record);
            } catch (NoSuchFileException e) {
                return Look.NONE;
            } catch (IOException | RuntimeException e) {
                boolean outOfReach = TributeRoomStore.worthAnotherRead(e);
                if (outOfReach && tries < READ_PAUSES_MS.length && pause(READ_PAUSES_MS[tries])) continue;
                LOGGER.warn("[DungeonTrain] tribute visit: could not read {}: {}", file, e.toString());
                return outOfReach ? Look.OUT_OF_REACH : Look.DAMAGED;
            }
        }
    }

    /** False when interrupted: there is no more time to wait. */
    private static boolean pause(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private List<Path> list() {
        if (!Files.isDirectory(dir())) return List.of();
        try (Stream<Path> files = Files.list(dir())) {
            return files.filter(Files::isRegularFile).toList();
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] tribute visit: could not list {}: {}", dir(), e.toString());
            return List.of();
        }
    }

    private static String name(Path file) {
        return file.getFileName().toString();
    }
}
