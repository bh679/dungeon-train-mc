package games.brennan.dungeontrain.discord;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataPackReportTest {

    @Test
    @DisplayName("vanilla's pack and packs inside mod jars are left out; folder and mod-made packs are kept")
    void reported() {
        assertFalse(DataPackReport.isReported("vanilla"));
        assertFalse(DataPackReport.isReported("mod_data"));
        assertFalse(DataPackReport.isReported("mod/adventureitemnames/mc_names"));
        assertTrue(DataPackReport.isReported("file/DT-0.1598-Complete-zh_cn"));
        assertTrue(DataPackReport.isReported("tectonic"));
    }

    @Test
    @DisplayName("kinds are the content folders, at the root or in an overlay, never loose files")
    void kinds() {
        assertEquals(List.of("function", "loot_table", "tags"), DataPackReport.kinds(Stream.of(
            "pack.mcmeta", "data/", "data/a/", "data/a/loose.json", "data/a/function/tick.mcfunction",
            "data/b/tags/", "overlay_48/data/a/loot_table/x.json", "x/y/data/a/recipe/z.json")));
    }

    @Test
    @DisplayName("a zip gets a hash and its kinds")
    void zip(@TempDir Path dir) throws IOException {
        Path zip = dir.resolve("p.zip");
        try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("data/a/function/tick.mcfunction"));
            z.closeEntry();
        }
        DataPackReport.Details d = DataPackReport.read(zip).orElseThrow();
        assertTrue(d.sha1().matches("[0-9a-f]{40}"), d.sha1());
        assertEquals(List.of("function"), d.kinds());
    }

    @Test
    @DisplayName("a folder pack gets its kinds and no hash")
    void folder(@TempDir Path dir) throws IOException {
        Files.createDirectories(dir.resolve("data/a/recipe/deeper"));
        Files.writeString(dir.resolve("data/a/notes.txt"), "x");
        DataPackReport.Details d = DataPackReport.read(dir).orElseThrow();
        assertNull(d.sha1());
        assertEquals(List.of("recipe"), d.kinds());
    }

    @Test
    @DisplayName("a broken zip and a missing file read as unknown, without throwing")
    void unreadable(@TempDir Path dir) throws IOException {
        Path bad = Files.writeString(dir.resolve("bad.zip"), "not a zip");
        assertTrue(DataPackReport.read(bad).isEmpty());
        assertTrue(DataPackReport.read(dir.resolve("gone.zip")).isEmpty());
    }
}
