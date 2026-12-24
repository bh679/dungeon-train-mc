package games.brennan.dungeontrain.player;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers what compressed NBT files hold, so an unchanged one is not unzipped again. Made for chests that
 * hold items a player keeps, so it never answers from memory alone: every {@link #read} first checks that the
 * file on disk still has the time, size and id it had, and reads it afresh when anything differs.
 *
 * <p>Someone else may write the same file (a restored backup, EnderChestPersistence, another game on the
 * computer). Two writes close together can carry the same time where the disk keeps it coarsely, so what is read
 * within {@link #SETTLE_MS} of the file's own time is not remembered.</p>
 *
 * <p>The tags handed out are the remembered ones: never edit one, copy it first. Any thread.</p>
 */
public final class CheckedNbtCache {

    /** The coarsest a file's time gets (FAT: 2 s), and a little over. */
    static final long SETTLE_MS = 2_500L;

    /** What tells one version of a file from another. {@code id} is null where the disk has none (Windows). */
    private record Stamp(FileTime time, long size, @Nullable Object id) {
        /** Null when there is no such file. */
        @Nullable
        static Stamp of(Path file) throws IOException {
            try {
                BasicFileAttributes a = Files.readAttributes(file, BasicFileAttributes.class);
                return a.isRegularFile() ? new Stamp(a.lastModifiedTime(), a.size(), a.fileKey()) : null;
            } catch (NoSuchFileException e) {
                return null;
            }
        }

        boolean settled(long now) {
            return time.toMillis() + SETTLE_MS < now;
        }
    }

    private record Held(Stamp stamp, CompoundTag root) {}

    private final Map<Path, Held> held = new ConcurrentHashMap<>();
    private final Disk disk;

    /**
     * How the files are reached. A test hands in one that refuses chosen files, to stand in for a file another
     * program has locked: the real thing can't be staged the same way on every system.
     */
    public interface Disk {
        Disk REAL = new Disk() {};

        default byte[] read(Path file) throws IOException {
            return Files.readAllBytes(file);
        }

        default void move(Path from, Path to, StandardCopyOption... options) throws IOException {
            Files.move(from, to, options);
        }

        default void delete(Path file) throws IOException {
            Files.deleteIfExists(file);
        }
    }

    public CheckedNbtCache() {
        this(Disk.REAL);
    }

    public CheckedNbtCache(Disk disk) {
        this.disk = disk;
    }

    /** {@code file} was read, and what it holds is not a tag: the file is damaged, not merely out of reach. */
    public static final class DamagedNbtException extends IOException {
        DamagedNbtException(Path file, Throwable cause) {
            super("damaged NBT file " + file + ": " + cause, cause);
        }
    }

    /**
     * What {@code file} holds now, not to be edited; an empty tag when there is no file.
     *
     * @throws DamagedNbtException when the file was read whole and does not parse
     * @throws IOException         when it could not be read at all (locked, no permission): it may be fine
     */
    public CompoundTag read(Path file) throws IOException {
        Stamp stamp = Stamp.of(file);
        if (stamp == null) {
            held.remove(file);
            return new CompoundTag();
        }
        Held known = held.get(file);
        if (known != null && known.stamp().equals(stamp)) return known.root();
        held.remove(file);
        long now = System.currentTimeMillis();
        CompoundTag root = parse(file, disk.read(file));
        if (stamp.settled(now) && Objects.equals(stamp, Stamp.of(file))) held.put(file, new Held(stamp, root));
        return root;
    }

    /** The bytes are in hand, so whatever goes wrong from here is the file's contents. */
    private static CompoundTag parse(Path file, byte[] bytes) throws DamagedNbtException {
        try {
            return NbtIo.readCompressed(new ByteArrayInputStream(bytes), NbtAccounter.unlimitedHeap());
        } catch (IOException | RuntimeException e) {
            throw new DamagedNbtException(file, e);
        }
    }

    /**
     * Make {@code root} what {@code file} holds, and remember it: it must not be edited afterwards. Written beside
     * the file and moved over it with {@code move}, so a crash mid-write can't cost the whole file. When this
     * throws, nothing is remembered.
     */
    public void write(Path file, CompoundTag root, StandardCopyOption... move) throws IOException {
        held.remove(file);
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        NbtIo.writeCompressed(root, temp);
        // Before the move, which keeps all three: after it, the file there could already be someone else's.
        Stamp stamp = Stamp.of(temp);
        disk.move(temp, file, move);
        if (stamp != null) held.put(file, new Held(stamp, root));
    }

    /** Remove {@code file}, and forget it. Nothing is thrown when there is no such file. */
    public void delete(Path file) throws IOException {
        held.remove(file);
        disk.delete(file);
    }

    /** Whether {@link #read} would answer from memory. */
    boolean remembers(Path file) throws IOException {
        Held known = held.get(file);
        return known != null && known.stamp().equals(Stamp.of(file));
    }

    public void clear() {
        held.clear();
    }
}
