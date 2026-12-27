package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.PortalRoomTemplateStore;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriageSnapshotTemplate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import java.util.UUID;

/**
 * Where a player's tribute room lives between runs: one compressed NBT file per player under the
 * player-data root ({@code <gameDir>/dungeontrain/tribute-rooms/<uuid>.nbt}), beside the achievements and
 * the other things that are the player's rather than the world's.
 *
 * <p>Outside any world on purpose. In singleplayer every death ends in a <em>new</em> world, so a room
 * kept in the world would be gone with it; here it is the player's, whatever world they are in.</p>
 *
 * <p>Every save is told to {@link games.brennan.dungeontrain.backup.RoomBackups}, which keeps a copy on the relay.</p>
 */
public final class TributeRoomStore {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SUB_DIR = "tribute-rooms";
    /** Rooms another one replaced, kept for good. */
    static final String REPLACED_DIR = "replaced";
    private static final long FLUSH_TIMEOUT_SECONDS = 60;
    /** How long a save may hold the server up when it is tried again later and nothing came out of the room. */
    static final Duration PLAY_WAIT = Duration.ofSeconds(5);
    /** How long when a block came out, or there is no later: the owner died or left, the room goes, the server stops. */
    static final Duration LAST_WAIT = Duration.ofSeconds(FLUSH_TIMEOUT_SECONDS);
    /** The waits between tries of a save that did not land: one more try than there are waits. */
    static final long[] SAVE_RETRY_PAUSES_MS = {100L, 400L, 1000L};
    /** How often a file that could not be opened is read before it counts as one that does not read. */
    private static final int READ_TRIES = 3;
    private static final long READ_RETRY_PAUSE_MS = 50L;

    /**
     * Every read and write of a room file, in the order asked: one thread, so a load queued after a
     * save always finds that save. During play the server waits on it only for an owner's build on the
     * train ({@link #await}), so nothing slow that isn't a room file belongs here.
     */
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "DungeonTrain-TributeRoomIO");
        thread.setDaemon(true);
        return thread;
    });

    /** The newest room queued for each file and not on disk yet: what a read of that file returns meanwhile. */
    private static final Map<Path, TributeRoomBlob> PENDING = new ConcurrentHashMap<>();

    /** The owner's name each room file was last saved under, so asking for it needs no read of the room. */
    private static final Map<Path, String> NAMES = new ConcurrentHashMap<>();

    /** Rooms being built in on the train, decoded. IO thread only. */
    private static final TributeRoomBases BASES = new TributeRoomBases();

    private TributeRoomStore() {}

    /**
     * {@code <gameDir>/dungeontrain/tribute-rooms/} — created on first save.
     *
     * <p>Beside the player-data folders, not under the user content root: anything under
     * {@code user/} is authored content, which the custom-content question asks about at every
     * reboard and which Free Play is gated on. A tribute room is the player's save, not their content.</p>
     */
    public static Path directory() {
        return PlayerDataPaths.dir(SUB_DIR);
    }

    /** {@code <uuid>.<key>.nbt}: one file per player per difficulty / Free Play ({@link TributeRoomKeys}). */
    static Path fileFor(String owner, String key) {
        return directory().resolve(owner + "." + key + ".nbt");
    }

    /** The file rooms were saved to before they were keyed: {@code <uuid>.nbt}, read when its difficulty is {@code key}. */
    static Path legacyFileFor(String owner) {
        return directory().resolve(owner + ".nbt");
    }

    /** A uuid as every relay-facing id writes it. */
    public static String dashless(UUID uuid) {
        return uuid.toString().replace("-", "");
    }

    /**
     * Whether {@code owner} has a room saved under {@code key}: its keyed file is there, or the un-keyed one
     * from before is and was last saved under that difficulty. The keyed file is not read.
     */
    public static boolean hasRoom(UUID owner, String key) {
        String id = dashless(owner);
        return hasRoom(fileFor(id, key), legacyFileFor(id), key);
    }

    static boolean hasRoom(Path file, Path legacy, String key) {
        if (Files.isRegularFile(file)) return true;
        return Files.isRegularFile(legacy) && read(legacy).filter(b -> key.equals(b.difficulty())).isPresent();
    }

    /** The saved room of {@code owner} under {@code key}, when there is one that reads. */
    public static Optional<TributeRoomBlob> load(UUID owner, String key) {
        return loadByOwner(dashless(owner), key);
    }

    /**
     * Every owner (dashless uuid) with a room saved under {@code key}, sorted, so a seeded draw is
     * stable. A room from before rooms were keyed counts when it was last saved under that difficulty.
     */
    public static List<String> owners(String key) {
        Path dir = directory();
        if (!Files.isDirectory(dir)) return List.of();
        String suffix = "." + key + ".nbt";
        try (Stream<Path> files = Files.list(dir)) {
            java.util.TreeSet<String> owners = new java.util.TreeSet<>();
            for (String n : files.map(f -> f.getFileName().toString()).toList()) {
                if (n.endsWith(suffix) && n.length() == 32 + suffix.length()) {
                    owners.add(n.substring(0, 32));
                } else if (n.endsWith(".nbt") && n.length() == 36) {
                    String owner = n.substring(0, 32);
                    if (!owners.contains(owner) && read(legacyFileFor(owner)).filter(b -> key.equals(b.difficulty())).isPresent()) {
                        owners.add(owner);
                    }
                }
            }
            return List.copyOf(owners);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] tribute room: could not list {}: {}", dir, e.toString());
            return List.of();
        }
    }

    /**
     * The saved room of the owner with dashless uuid {@code owner} under {@code key}, when it reads: the
     * keyed file, else the un-keyed one from before when its difficulty is {@code key}.
     */
    public static Optional<TributeRoomBlob> loadByOwner(String owner, String key) {
        return loadByOwner(fileFor(owner, key), legacyFileFor(owner), key);
    }

    static Optional<TributeRoomBlob> loadByOwner(Path file, Path legacy, String key) {
        Optional<TributeRoomBlob> room = read(file).or(() -> read(legacy).filter(b -> key.equals(b.difficulty())));
        // Only when none is known: a save may have landed since this read began, and its name is the newer one.
        room.ifPresent(b -> NAMES.putIfAbsent(file, b.ownerName()));
        return room;
    }

    /**
     * The name {@code owner}'s room under {@code key} was last saved under: {@link #loadByOwner}'s, without reading
     * the room when it was read or saved before. Empty when they have no room there.
     */
    static Optional<String> ownerName(String owner, String key) {
        return ownerName(fileFor(owner, key), legacyFileFor(owner), key);
    }

    static Optional<String> ownerName(Path file, Path legacy, String key) {
        TributeRoomBlob pending = PENDING.get(file);
        String known = pending != null ? pending.ownerName() : NAMES.get(file);
        return known != null ? Optional.of(known) : loadByOwner(file, legacy, key).map(TributeRoomBlob::ownerName);
    }

    /** {@link #load}, read on the IO thread. Completes there; the caller hops back to the server itself. */
    public static CompletableFuture<Optional<TributeRoomBlob>> loadAsync(UUID owner, String key) {
        return CompletableFuture.supplyAsync(() -> load(owner, key), IO);
    }

    /** {@link #loadByOwner}, read on the IO thread. Completes there. */
    public static CompletableFuture<Optional<TributeRoomBlob>> loadByOwnerAsync(String owner, String key) {
        return CompletableFuture.supplyAsync(() -> loadByOwner(owner, key), IO);
    }

    /**
     * {@link #loadByOwner} for the owner's build on the train: the room stays in memory for their next save.
     * IO thread. Only its name and report may be handed on; its blocks are shared with every later save.
     */
    static Optional<TributeRoomBlob> loadToEdit(String owner, String key) {
        Optional<TributeRoomBlob> keyed = loadToEdit(fileFor(owner, key));
        return keyed.isPresent() ? keyed : loadByOwner(owner, key);
    }

    static Optional<TributeRoomBlob> loadToEdit(Path file) {
        TributeRoomBlob pending = PENDING.get(file);
        return pending != null ? Optional.of(pending) : BASES.load(file, TributeRoomStore::readFile);
    }

    /** {@link #loadToEdit}, on the IO thread. Completes there. */
    public static CompletableFuture<Optional<TributeRoomBlob>> loadToEditAsync(String owner, String key) {
        return supplyIo(() -> loadToEdit(owner, key));
    }

    /** Nobody builds in this room on the train any more: stop keeping it in memory. */
    static void doneEditing(String owner, String key) {
        runIo(() -> BASES.forget(fileFor(owner, key)));
    }

    /** {@link #doneEditing} for every room. */
    static void doneEditing() {
        runIo(BASES::clear);
    }

    private static Optional<TributeRoomBlob> read(Path file) {
        TributeRoomBlob pending = PENDING.get(file);
        return pending != null ? Optional.of(pending) : readFile(file);
    }

    /**
     * The room in {@code file}. Empty when there is no file, and also when there is one that does not read: that
     * is not "no room", so nothing may be saved over it before it is kept ({@link #keptBeforeFirstSave}).
     */
    static Optional<TributeRoomBlob> readFile(Path file) {
        if (!Files.isRegularFile(file)) return Optional.empty();
        for (int attempt = 1; ; attempt++) {
            try {
                TributeRoomBlob blob = TributeRoomBlob.decode(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
                if (blob == null) LOGGER.warn("[DungeonTrain] tribute room: {} is not a room this build reads; it is kept if one is saved in its place", file);
                return Optional.ofNullable(blob);
            } catch (IOException | RuntimeException e) {
                // A file something else holds open for a moment reads on the next try; a damaged one never will.
                if (attempt < READ_TRIES && worthAnotherRead(e) && pause(READ_RETRY_PAUSE_MS)) continue;
                LOGGER.warn("[DungeonTrain] tribute room: {} does not read; it is kept if one is saved in its place: {}", file, e.toString());
                return Optional.empty();
            }
        }
    }

    /**
     * Whether no room is to be had from {@code file}, nor from the un-keyed {@code legacy} one under {@code key}: it
     * is gone or damaged. False for a file that is only out of reach now, or that reads after all: asked again, it may.
     */
    static boolean lost(Path file, Path legacy, String key) {
        return lost(file, blob -> true) && lost(legacy, blob -> key.equals(blob.difficulty()));
    }

    private static boolean lost(Path file, java.util.function.Predicate<TributeRoomBlob> counts) {
        // Not the same as "no regular file there": that is also the answer for a folder that can't be looked into.
        if (Files.notExists(file)) return true;
        try {
            TributeRoomBlob blob = TributeRoomBlob.decode(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
            return blob == null || !counts.test(blob);
        } catch (IOException | RuntimeException e) {
            return !worthAnotherRead(e);
        }
    }

    /** Whether {@code e} is the file being out of reach, not what is in it being wrong. */
    static boolean worthAnotherRead(Exception e) {
        return e instanceof IOException && !(e instanceof java.util.zip.ZipException)
            && !(e instanceof java.io.EOFException) && !(e instanceof java.io.UTFDataFormatException);
    }

    /** False when interrupted: then nothing more is tried. */
    private static boolean pause(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Queue {@code blob} to be written to {@code file}, and return at once. Reads see it from this moment on.
     * Completes on the IO thread with whether it landed. Like every write below, only for {@link TributeRoomWrites},
     * which puts a room still waiting to be saved there first.
     */
    static CompletableFuture<Boolean> saveAsync(Path file, TributeRoomBlob blob) {
        return saveAsync(file, blob, SAVE_RETRY_PAUSES_MS);
    }

    static CompletableFuture<Boolean> saveAsync(Path file, TributeRoomBlob blob, long[] pauses) {
        return saveAsync(file, blob, pauses, TributeRoomStore::write);
    }

    /**
     * @param pauses the wait before each further try of a write that did not land
     * @param writer {@link #write}, or a test's stand-in for a disk that fails
     */
    static CompletableFuture<Boolean> saveAsync(Path file, TributeRoomBlob blob, long[] pauses,
                                                java.util.function.BiPredicate<Path, TributeRoomBlob> writer) {
        return saveAsync(file, blob, pauses, writer, () -> blob);
    }

    /** @param onTurn asked on the IO thread as the save's turn comes: the room to write for {@code blob}, or null not to */
    static CompletableFuture<Boolean> saveAsync(Path file, TributeRoomBlob blob, long[] pauses,
                                                java.util.function.BiPredicate<Path, TributeRoomBlob> writer,
                                                java.util.function.Supplier<TributeRoomBlob> onTurn) {
        PENDING.put(file, blob);
        return CompletableFuture.supplyAsync(() -> {
            // A newer save of this file is queued behind this one; that one decides what it holds.
            if (PENDING.get(file) != blob) return true;
            TributeRoomBlob now = null;
            try {
                now = onTurn.get();
            } catch (Throwable t) {
                LOGGER.warn("[DungeonTrain] tribute room: could not save {}'s room: {}", blob.ownerName(), t.toString());
            }
            if (now == null) {
                PENDING.remove(file, blob);
                return false;
            }
            return now != blob && !PENDING.replace(file, blob, now) || saveQueued(file, now, pauses, writer);
        }, IO);
    }

    /**
     * {@link #saveAsync} for a caller already on the IO thread, which waiting on that would never see land:
     * kept first, tried again, and on disk (or not) before this returns. For the waiting room itself
     * ({@link TributeVisitWaitingRoom}); anything else goes through {@link TributeRoomWrites}.
     */
    static boolean saveOnIo(TributeRoomBlob blob) {
        if (!TributeRoomKeys.isKey(blob.difficulty())) return false;
        return saveOnIo(fileFor(blob.owner(), blob.difficulty()), blob, SAVE_RETRY_PAUSES_MS, TributeRoomStore::write);
    }

    static boolean saveOnIo(Path file, TributeRoomBlob blob, long[] pauses,
                            java.util.function.BiPredicate<Path, TributeRoomBlob> writer) {
        PENDING.put(file, blob);
        return saveQueued(file, blob, pauses, writer);
    }

    /** One queued save's turn on the IO thread. True when it landed, or a newer save of the file is to decide. */
    private static boolean saveQueued(Path file, TributeRoomBlob blob, long[] pauses,
                                      java.util.function.BiPredicate<Path, TributeRoomBlob> writer) {
        try {
            // A newer save of this file is queued behind this one; that one decides what it holds.
            if (PENDING.get(file) != blob) return true;
            return writeFirst(file, blob, pauses, writer, () -> PENDING.get(file) != blob);
        } catch (Throwable t) {
            // Never let one bad room take the IO thread, or everything queued behind it, down.
            LOGGER.warn("[DungeonTrain] tribute room: could not save {}'s room: {}", blob.ownerName(), t.toString());
            return false;
        } finally {
            PENDING.remove(file, blob);
        }
    }

    /**
     * Write {@code blob} now: what it replaces kept first ({@link #keptBeforeFirstSave}), and tried again. IO thread.
     *
     * @param overtaken whether a newer save is to decide instead, asked before each further try: then true
     */
    static boolean writeFirst(Path file, TributeRoomBlob blob, long[] pauses, java.util.function.BiPredicate<Path, TributeRoomBlob> writer,
                              java.util.function.BooleanSupplier overtaken) {
        if (!keptBeforeFirstSave(file, blob, System.currentTimeMillis())) {
            LOGGER.warn("[DungeonTrain] tribute room: {}'s room is not saved: the file already there could not be kept first", blob.ownerName());
            return false;
        }
        long started = System.nanoTime();
        for (int tries = 1; ; tries++) {
            if (writeAndTell(file, blob, writer)) {
                LOGGER.debug("[DungeonTrain] tribute room: wrote {} in {} ms, try {}", file.getFileName(), (System.nanoTime() - started) / 1_000_000L, tries);
                return true;
            }
            if (tries > pauses.length) {
                LOGGER.warn("[DungeonTrain] tribute room: {}'s room did not save in {} tries", blob.ownerName(), tries);
                return false;
            }
            if (!pause(pauses[tries - 1])) return false;
            if (overtaken.getAsBoolean()) return true;
        }
    }

    /** Write {@code blob} once, and tell the backups when it landed. IO thread. */
    static boolean writeAndTell(Path file, TributeRoomBlob blob, java.util.function.BiPredicate<Path, TributeRoomBlob> writer) {
        if (!writer.test(file, blob)) return false;
        tellBackups(file);
        return true;
    }

    /** Run {@code task} on the room files' IO thread, in order with every read and write queued so far. */
    public static CompletableFuture<Void> runIo(Runnable task) {
        return CompletableFuture.runAsync(task, IO);
    }

    /** {@code task}'s answer, computed on the room files' IO thread. */
    static <T> CompletableFuture<T> supplyIo(java.util.function.Supplier<T> task) {
        return CompletableFuture.supplyAsync(task, IO);
    }

    /** Wait for every queued read and write to finish. For the server stopping only. */
    public static void flush() {
        try {
            IO.submit(() -> {}).get(FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOGGER.warn("[DungeonTrain] tribute room: flush interrupted");
        } catch (ExecutionException | TimeoutException e) {
            LOGGER.warn("[DungeonTrain] tribute room: flush did not finish: {}", e.toString());
        }
    }

    /** The relay's copy is a bonus: nothing about it may make a save that landed look failed. */
    private static void tellBackups(Path file) {
        try {
            games.brennan.dungeontrain.backup.RoomBackups.get().saved(file.getFileName().toString());
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] tribute room: {} saved, but not queued for the relay: {}", file.getFileName(), t.toString());
        }
    }

    /**
     * Keep a copy of {@code owner}'s room file under {@code key} in {@link #REPLACED_DIR}, where nothing reads it as a
     * room: another is about to take its place. True when there is nothing to keep; false when it could not be
     * kept, and then nothing may replace it. The bytes as they are, so one that doesn't read is kept too. IO thread.
     */
    static boolean putAside(Path rooms, String owner, String key, long nowMs) {
        Path file = roomFile(rooms, owner, key);
        return !Files.exists(file) || copyAside(file, rooms.resolve(REPLACED_DIR), owner + "." + key, nowMs);
    }

    /**
     * {@link #putAside} ahead of a save that may fail and be tried again, any number of times: a room already kept
     * exactly as it is now is not kept again.
     */
    static boolean putAsideOnce(Path rooms, String owner, String key, long nowMs) {
        Path file = roomFile(rooms, owner, key);
        return !Files.exists(file) || copyAsideOnce(file, rooms.resolve(REPLACED_DIR), owner + "." + key, nowMs);
    }

    /** The file {@code owner}'s room under {@code key} is in: the keyed one, or the un-keyed one from before. */
    private static Path roomFile(Path rooms, String owner, String key) {
        Path file = rooms.resolve(owner + "." + key + ".nbt");
        Path legacy = rooms.resolve(owner + ".nbt");
        return !Files.exists(file) && read(legacy).filter(b -> key.equals(b.difficulty())).isPresent() ? legacy : file;
    }

    /**
     * {@link #putAsideOnce} for a first save: {@code blob} was built on the default, so whatever {@code file} holds is
     * not in it. That is a room that did not read, or one of another size than the template's, and never nothing:
     * with no file there the default is all there was. True when there is nothing to keep. IO thread.
     */
    static boolean keptBeforeFirstSave(Path file, TributeRoomBlob blob, long nowMs) {
        if (blob.revision() != 1 || !Files.exists(file)) return true;
        String name = file.getFileName().toString();
        String stem = name.endsWith(".nbt") ? name.substring(0, name.length() - 4) : name;
        LOGGER.warn("[DungeonTrain] tribute room: {}'s first save is about to replace {}, which it was not built on", blob.ownerName(), name);
        return copyAsideOnce(file, file.resolveSibling(REPLACED_DIR), stem, nowMs);
    }

    private static boolean copyAsideOnce(Path file, Path keptDir, String stem, long nowMs) {
        return isKept(file, keptDir, stem) || copyAside(file, keptDir, stem, nowMs);
    }

    /** Whether one of the copies kept as {@code stem} is {@code file}, byte for byte. */
    private static boolean isKept(Path file, Path keptDir, String stem) {
        if (!Files.isDirectory(keptDir)) return false;
        try (Stream<Path> kept = Files.list(keptDir)) {
            for (Path copy : kept.toList()) {
                String name = copy.getFileName().toString();
                if (name.startsWith(stem + ".") && name.endsWith(".nbt") && Files.mismatch(file, copy) == -1L) return true;
            }
            return false;
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] tribute room: could not tell whether {} is kept already; keeping it again: {}", file, e.toString());
            return false;
        }
    }

    /** Copied under another name first, so a copy cut short never passes for one that is kept. */
    private static boolean copyAside(Path file, Path keptDir, String stem, long nowMs) {
        Path to = keptDir.resolve(stem + "." + nowMs + ".nbt");
        Path tmp = keptDir.resolve(to.getFileName() + ".tmp");
        try {
            Files.createDirectories(keptDir);
            Files.copy(file, tmp, StandardCopyOption.REPLACE_EXISTING);
            Files.move(tmp, to);
            LOGGER.info("[DungeonTrain] tribute room: {} kept as {}/{}", file.getFileName(), REPLACED_DIR, to.getFileName());
            return true;
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] tribute room: could not put {} aside: {}", file, e.toString());
            tmp.toFile().delete();
            return false;
        }
    }

    /**
     * What became of a write the server waited for. {@code NO}: it did not land and never will.
     * {@code UNKNOWN}: it had started, did not finish in time, and may still land.
     */
    public enum Landed { YES, NO, UNKNOWN }

    /**
     * Run {@code write} on the room files' IO thread, in order with everything queued so far, and wait up to
     * {@code wait} for its answer. One that has not started by then never will.
     */
    static Landed await(java.util.function.BooleanSupplier write, Duration wait) {
        return await(IO, write, wait);
    }

    static Landed await(ExecutorService io, java.util.function.BooleanSupplier write, Duration wait) {
        // Taken by whichever comes first: the write starting, or the server giving up on it.
        AtomicBoolean taken = new AtomicBoolean();
        try {
            return io.submit(() -> taken.compareAndSet(false, true) && write.getAsBoolean())
                .get(wait.toMillis(), TimeUnit.MILLISECONDS) ? Landed.YES : Landed.NO;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOGGER.warn("[DungeonTrain] tribute room: interrupted waiting for a save");
            return givenUp(taken);
        } catch (TimeoutException e) {
            Landed landed = givenUp(taken);
            LOGGER.warn("[DungeonTrain] tribute room: a save did not {} in {} ms", landed == Landed.NO ? "start" : "finish", wait.toMillis());
            return landed;
        } catch (ExecutionException e) {
            LOGGER.warn("[DungeonTrain] tribute room: a save failed: {}", String.valueOf(e.getCause()));
            return Landed.NO;
        }
    }

    private static Landed givenUp(AtomicBoolean taken) {
        return taken.compareAndSet(false, true) ? Landed.NO : Landed.UNKNOWN;
    }

    /**
     * Write {@code blob}, folded onto {@code base} (what {@link #loadToEdit} gave), now, and keep it for the next
     * fold. IO thread. When {@code base} is itself still queued it is already inside {@code blob}, so it must not be
     * written over it afterwards. False, and nothing written, when another room was queued since {@code base} was
     * read: {@code blob} lacks it, and must be folded again.
     */
    static boolean saveOver(Path file, TributeRoomBlob base, TributeRoomBlob blob) {
        return saveOver(file, base, blob, TributeRoomStore::write);
    }

    static boolean saveOver(Path file, TributeRoomBlob base, TributeRoomBlob blob,
                            java.util.function.BiPredicate<Path, TributeRoomBlob> writer) {
        TributeRoomBlob queued = PENDING.get(file);
        if (PENDING.compute(file, (f, now) -> now == null || now == base ? blob : now) != blob) {
            LOGGER.info("[DungeonTrain] tribute room: {} has a newer save queued; this one is tried again on top of it", file.getFileName());
            return false;
        }
        boolean ok = false;
        try {
            ok = writer.test(file, blob);
            if (ok) BASES.wrote(file, blob);
        } finally {
            PENDING.remove(file, blob);
            if (!ok && queued != null) PENDING.putIfAbsent(file, queued);
        }
        if (ok) tellBackups(file);
        return ok;
    }

    /** Atomic: a crash mid-write leaves the old file. IO thread. */
    static boolean write(Path file, TributeRoomBlob blob) {
        BASES.forget(file);
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            NbtIo.writeCompressed(blob.encode(), tmp);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            NAMES.put(file, blob.ownerName());
            return true;
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] tribute room: could not save {}'s room to {}: {}", blob.ownerName(), file, e.toString());
            return false;
        }
    }

    /** {@link #defaultFor(ServerLevel, ServerPlayer, CarriageDims, String)} under the key {@code player} has now. */
    public static Optional<TributeRoomBlob> defaultFor(ServerLevel level, ServerPlayer player, CarriageDims dims) {
        return defaultFor(level, player, dims, TributeRoomKeys.keyFor(level, player));
    }

    /**
     * The untouched default for {@code player} under {@code key}: the blocks of the template drawn for them
     * ({@link TributeRoomStarts}), read through the same template store the stamp reads.
     * Empty when the template is missing, which is a build fault worth refusing the visit over.
     */
    static Optional<TributeRoomBlob> defaultFor(ServerLevel level, ServerPlayer player, CarriageDims dims, String key) {
        String start = TributeRoomStarts.pick(level, dashless(player.getUUID()), key, dims);
        Optional<StructureTemplate> template = PortalRoomTemplateStore.get(level, start, dims);
        if (template.isEmpty()) {
            LOGGER.error("[DungeonTrain] tribute room: bundled template '{}' is missing", start);
            return Optional.empty();
        }
        CompoundTag templateTag = template.get().save(new CompoundTag());
        CompoundTag snapshot = TributeRoomLegacy.migrate(CarriageSnapshotTemplate.fromTemplateTag(templateTag));
        return Optional.of(TributeRoomBlob.initial(dashless(player.getUUID()), player.getGameProfile().getName(), snapshot)
            .withKey(key));
    }

    /**
     * {@code player}'s room, or the default when they have none — or when what is on disk is not the
     * one box a tribute room is laid into (a template resize since it was saved), or does not read: the
     * visit starts from the default rather than clipping it, and its first save keeps that file in
     * {@link #REPLACED_DIR} before taking its place ({@link #keptBeforeFirstSave}).
     */
    public static Optional<TributeRoomBlob> loadOrDefault(ServerLevel level, ServerPlayer player, CarriageDims dims) {
        String key = TributeRoomKeys.keyFor(level, player);
        return orDefault(level, player, dims, key, load(player.getUUID(), key));
    }

    /** {@link #loadOrDefault} once {@code saved} has been read: the size check and the default. Server thread. */
    public static Optional<TributeRoomBlob> orDefault(ServerLevel level, ServerPlayer player, CarriageDims dims, String key,
                                                      Optional<TributeRoomBlob> saved) {
        if (saved.isPresent()) {
            if (saved.get().matches(TributeRooms.size(level, dims))) return saved;
            LOGGER.warn("[DungeonTrain] tribute room: {}'s saved room is not the template's size — starting from the default",
                player.getGameProfile().getName());
        }
        return defaultFor(level, player, dims, key);
    }
}
