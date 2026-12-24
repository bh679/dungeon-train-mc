package games.brennan.dungeontrain.player;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckedNbtCacheTest {

    @TempDir
    Path dir;
    private Path file;
    private final CheckedNbtCache cache = new CheckedNbtCache();

    @BeforeEach
    void setUp() {
        file = dir.resolve("a.dat");
    }

    private static CompoundTag tag(int value) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("v", value);
        return tag;
    }

    private void outside(int value, long ageMs) throws IOException {
        NbtIo.writeCompressed(tag(value), file);
        Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis() - ageMs));
    }

    @Test
    @DisplayName("our own write is remembered, and is what the disk holds")
    void ownWrite() throws IOException {
        CompoundTag root = tag(1);
        cache.write(file, root, StandardCopyOption.REPLACE_EXISTING);
        assertSame(root, cache.read(file));
        assertEquals(StoredChestFile.read(file), cache.read(file));
    }

    @Test
    @DisplayName("an unchanged file is read once")
    void readOnce() throws IOException {
        outside(1, 60_000);
        assertSame(cache.read(file), cache.read(file));
    }

    @Test
    @DisplayName("a file someone else replaced, added or removed is seen at once")
    void changedOutside() throws IOException {
        assertTrue(cache.read(file).isEmpty());
        outside(1, 60_000);
        assertEquals(tag(1), cache.read(file));
        outside(2, 50_000);
        assertEquals(tag(2), cache.read(file));
        cache.write(file, tag(3), StandardCopyOption.REPLACE_EXISTING);
        outside(4, 40_000);
        assertEquals(tag(4), cache.read(file));
        Files.delete(file);
        assertTrue(cache.read(file).isEmpty());
    }

    @Test
    @DisplayName("a rewrite with the same time and size is seen, as a file just written is not remembered yet")
    void sameInstantRewrite() throws IOException {
        outside(1, 0);
        FileTime time = Files.getLastModifiedTime(file);
        long size = Files.size(file);
        assertEquals(tag(1), cache.read(file));
        assertFalse(cache.remembers(file));
        NbtIo.writeCompressed(tag(2), file);
        Files.setLastModifiedTime(file, time);
        assertEquals(size, Files.size(file));
        assertEquals(tag(2), cache.read(file));
    }

    @Test
    @DisplayName("a write that fails leaves the old file and nothing remembered")
    void failedWrite() throws IOException {
        cache.write(file, tag(1), StandardCopyOption.REPLACE_EXISTING);
        Files.createDirectory(dir.resolve("a.dat.tmp"));
        assertThrows(IOException.class, () -> cache.write(file, tag(2), StandardCopyOption.REPLACE_EXISTING));
        assertFalse(cache.remembers(file));
        assertEquals(tag(1), cache.read(file));
    }

    @Test
    @DisplayName("a damaged file throws, however often it is asked")
    void damaged() throws IOException {
        cache.write(file, tag(1), StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(file, "not nbt");
        assertThrows(CheckedNbtCache.DamagedNbtException.class, () -> cache.read(file));
        assertThrows(CheckedNbtCache.DamagedNbtException.class, () -> cache.read(file));
    }

    @Test
    @DisplayName("a file that can't be read is not called damaged: it may be fine")
    void outOfReach() throws IOException {
        outside(1, 60_000);
        Files.setPosixFilePermissions(file, java.util.Set.of());
        org.junit.jupiter.api.Assumptions.assumeFalse(Files.isReadable(file));
        try {
            IOException thrown = assertThrows(IOException.class, () -> cache.read(file));
            assertFalse(thrown instanceof CheckedNbtCache.DamagedNbtException, thrown.toString());
        } finally {
            Files.setPosixFilePermissions(file, java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
        }
        assertEquals(tag(1), cache.read(file));
    }

    @Test
    void clearForgets() throws IOException {
        cache.write(file, tag(1), StandardCopyOption.REPLACE_EXISTING);
        cache.clear();
        assertFalse(cache.remembers(file));
        assertEquals(tag(1), cache.read(file));
    }
}
