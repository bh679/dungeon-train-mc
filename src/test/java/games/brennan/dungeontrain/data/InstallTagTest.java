package games.brennan.dungeontrain.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link InstallTag}: one stable public name per install, and never an install key made by asking. */
final class InstallTagTest {

    @AfterEach
    void reset() {
        InstallTag.resetForTests();
        InstallKey.resetForTests();
    }

    @Test
    @DisplayName("made once, 32 hex, and the same after a restart")
    void stableAcrossSessions(@TempDir Path dir) {
        InstallTag.useDirectoryForTests(dir);
        String tag = InstallTag.get().orElseThrow();
        assertTrue(tag.matches("[0-9a-f]{32}"), tag);
        InstallTag.useDirectoryForTests(dir); // forgets what it held in memory, as a new launch does
        assertEquals(tag, InstallTag.get().orElseThrow());
    }

    @Test
    @DisplayName("two installs get different tags")
    void differsPerInstall(@TempDir Path a, @TempDir Path b) {
        InstallTag.useDirectoryForTests(a);
        String first = InstallTag.get().orElseThrow();
        InstallTag.useDirectoryForTests(b);
        assertNotEquals(first, InstallTag.get().orElseThrow());
    }

    @Test
    @DisplayName("asking for the tag never makes an install key")
    void makesNoInstallKey(@TempDir Path dir) {
        InstallKey.useDirectoryForTests(dir);
        InstallTag.useDirectoryForTests(dir);
        InstallTag.get().orElseThrow();
        assertFalse(Files.exists(dir.resolve(InstallKey.FILE_NAME)));
        assertFalse(InstallKey.sealedBefore());
    }

    @Test
    @DisplayName("no tag when it can't be kept: one that changed every launch would look like a new computer")
    void emptyWhenUnwritable(@TempDir Path dir) throws Exception {
        Path blocked = dir.resolve("file");
        Files.writeString(blocked, "not a folder");
        InstallTag.useDirectoryForTests(blocked);
        assertTrue(InstallTag.get().isEmpty());
    }

    @Test
    @DisplayName("a damaged tag file is replaced")
    void replacesDamagedFile(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(InstallTag.FILE_NAME), "nope");
        InstallTag.useDirectoryForTests(dir);
        String tag = InstallTag.get().orElseThrow();
        assertEquals(tag, Files.readString(dir.resolve(InstallTag.FILE_NAME)));
    }
}
