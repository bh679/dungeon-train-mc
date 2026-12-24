package games.brennan.dungeontrain.tribute;

import games.brennan.dungeontrain.player.CheckedNbtCache;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Set;

/** A disk on which chosen files act as held by another program: the same on every system, unlike permissions. */
public final class LockedDisk implements CheckedNbtCache.Disk {

    public final Set<Path> noRead = new HashSet<>();
    public final Set<Path> noWrite = new HashSet<>();
    public final Set<Path> noDelete = new HashSet<>();

    public CheckedNbtCache cache() {
        return new CheckedNbtCache(this);
    }

    @Override
    public byte[] read(Path file) throws IOException {
        if (noRead.contains(file)) throw new AccessDeniedException(file.toString());
        return CheckedNbtCache.Disk.super.read(file);
    }

    @Override
    public void move(Path from, Path to, StandardCopyOption... options) throws IOException {
        if (noWrite.contains(to)) throw new AccessDeniedException(to.toString());
        CheckedNbtCache.Disk.super.move(from, to, options);
    }

    @Override
    public void delete(Path file) throws IOException {
        if (noDelete.contains(file)) throw new AccessDeniedException(file.toString());
        CheckedNbtCache.Disk.super.delete(file);
    }
}
