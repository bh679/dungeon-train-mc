package games.brennan.dungeontrain.portal.tribute;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.ref.SoftReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * The stored rooms owners are building in on the train, kept decoded, so that a save the server waits for is a
 * write and not a read of the whole room first.
 *
 * <p>A kept room counts only while its file is the very one it was read from or written to ({@link Stamp});
 * otherwise it is read again. Every write {@link TributeRoomStore} makes forgets it first, and only a landed live
 * save puts the new one back. Softly held: when memory is short it goes, and the next save reads the file.</p>
 *
 * <p>Room IO thread only: not synchronised.</p>
 */
final class TributeRoomBases {

    /** Which file, as it stood: any other write to it changes at least one of these. */
    private record Stamp(long size, long modified, @Nullable Object fileKey) {}

    private record Kept(SoftReference<TributeRoomBlob> room, Stamp stamp) {}

    private final Map<Path, Kept> kept = new HashMap<>();

    /** The room in {@code file}: the kept one while it is still what the file holds, else what {@code reader} reads, kept. */
    Optional<TributeRoomBlob> load(Path file, Function<Path, Optional<TributeRoomBlob>> reader) {
        // Before the read: a file replaced during it no longer matches, and is read again next time.
        Stamp now = stampOf(file);
        Kept known = kept.get(file);
        if (known != null && now != null && known.stamp().equals(now)) {
            TributeRoomBlob room = known.room().get();
            if (room != null) return Optional.of(room);
        }
        kept.remove(file);
        Optional<TributeRoomBlob> read = reader.apply(file);
        if (now != null) read.ifPresent(room -> kept.put(file, new Kept(new SoftReference<>(room), now)));
        return read;
    }

    /** {@code room} was just written to {@code file}. */
    void wrote(Path file, TributeRoomBlob room) {
        Stamp now = stampOf(file);
        if (now == null) kept.remove(file);
        else kept.put(file, new Kept(new SoftReference<>(room), now));
    }

    void forget(Path file) {
        kept.remove(file);
    }

    void clear() {
        kept.clear();
    }

    /** Null when there is no such file, or it can't be told: then nothing is kept for it. */
    @Nullable
    private static Stamp stampOf(Path file) {
        try {
            BasicFileAttributes a = Files.readAttributes(file, BasicFileAttributes.class);
            return a.isRegularFile() ? new Stamp(a.size(), a.lastModifiedTime().to(java.util.concurrent.TimeUnit.NANOSECONDS), a.fileKey()) : null;
        } catch (IOException e) {
            return null;
        }
    }
}
