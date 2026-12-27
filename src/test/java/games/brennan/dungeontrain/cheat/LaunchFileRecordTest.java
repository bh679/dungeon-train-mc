package games.brennan.dungeontrain.cheat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Only a file that is still the one the game loaded may be verified by reading it again. */
class LaunchFileRecordTest {

    private static final String SHA = "a".repeat(40);

    @TempDir
    Path mods;
    private Path jar;

    @BeforeEach
    void launch() throws IOException {
        LaunchFileRecord.resetForTest();
        jar = Files.writeString(mods.resolve("mod.jar"), "altered!");
        LaunchFileRecord.take(List.of(jar, Files.writeString(mods.resolve("other.jar"), "other")));
    }

    @AfterEach
    void forget() {
        LaunchFileRecord.resetForTest();
    }

    private static ModFileFingerprint file(String name) {
        return new ModFileFingerprint(name, 8, SHA, 0, List.of("mod"));
    }

    private static ModFileFingerprint generated(String name, String carrier) {
        return new ModFileFingerprint(name, 8, SHA, 0, List.of("mod"), List.of(), SHA, carrier);
    }

    @Test
    @DisplayName("A file untouched since launch may be read again, so a bad read still clears")
    void untouched() {
        assertTrue(LaunchFileRecord.unchanged(file("mod.jar")));
        var files = List.of(file("mod.jar"), file("other.jar"));
        assertEquals(files, LaunchFileRecord.settle(List.of("mod.jar"), files));
        assertFalse(LaunchFileRecord.isDistrusted("mod.jar"));
    }

    @Test
    @DisplayName("Another size or another modified time is another file")
    void sizeOrTime() throws IOException {
        FileTime was = Files.getLastModifiedTime(jar);
        Files.writeString(jar, "a longer file");
        Files.setLastModifiedTime(jar, was);
        assertFalse(LaunchFileRecord.unchanged(file("mod.jar")));

        Path other = mods.resolve("other.jar");
        Files.setLastModifiedTime(other, FileTime.fromMillis(was.toMillis() + 60_000));
        assertFalse(LaunchFileRecord.unchanged(file("other.jar")));
    }

    @Test
    @DisplayName("A file moved into its place is another file, even at the same size and time")
    void replaced() throws IOException {
        Object key = Files.readAttributes(jar, java.nio.file.attribute.BasicFileAttributes.class).fileKey();
        org.junit.jupiter.api.Assumptions.assumeTrue(key != null, "no file identity here (Windows)");
        FileTime was = Files.getLastModifiedTime(jar);
        Path genuine = Files.writeString(mods.resolve("genuine.tmp"), "genuine!");
        Files.setLastModifiedTime(genuine, was);
        Files.move(genuine, jar, StandardCopyOption.REPLACE_EXISTING);
        assertEquals(was, Files.getLastModifiedTime(jar));
        assertFalse(LaunchFileRecord.unchanged(file("mod.jar")));
    }

    @Test
    @DisplayName("A file that is gone, or was not there at launch, is never read again")
    void goneOrNew() throws IOException {
        assertFalse(LaunchFileRecord.unchanged(file("new.jar")));
        Files.delete(jar);
        assertFalse(LaunchFileRecord.unchanged(file("mod.jar")));
    }

    @Test
    @DisplayName("A generated file also needs the jar it came from to be unchanged")
    void carrier() throws IOException {
        assertTrue(LaunchFileRecord.unchanged(generated("mod.jar", "other.jar")));
        Files.writeString(mods.resolve("other.jar"), "swapped carrier");
        assertFalse(LaunchFileRecord.unchanged(generated("mod.jar", "other.jar")));
    }

    @Test
    @DisplayName("A file swapped while it was read stays unverified for the session, even if put back")
    void swappedDuringRead() throws IOException {
        FileTime was = Files.getLastModifiedTime(jar);
        Files.setLastModifiedTime(jar, FileTime.fromMillis(was.toMillis() + 60_000));
        var files = List.of(file("mod.jar"), file("other.jar"));
        assertEquals(List.of(file("other.jar")), LaunchFileRecord.settle(List.of("mod.jar"), files));
        assertTrue(LaunchFileRecord.isDistrusted("mod.jar"));

        Files.setLastModifiedTime(jar, was);
        assertFalse(LaunchFileRecord.unchanged(file("mod.jar")));
        // Its fresh hash is approved, and it still does not verify.
        var known = Map.of("mod", Set.<String>of());
        assertNotEquals(UnapprovedModIntegrity.Tier.VERIFIED,
            UnapprovedModIntegrity.tierOf(file("mod.jar"), Set.of(SHA), known));
        assertEquals(UnapprovedModIntegrity.Tier.VERIFIED,
            UnapprovedModIntegrity.tierOf(file("other.jar"), Set.of(SHA), known));
    }
}
