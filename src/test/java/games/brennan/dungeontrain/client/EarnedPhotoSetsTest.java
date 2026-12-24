package games.brennan.dungeontrain.client;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An advancement reset puts the photos away as a set of their own, and never loses one. */
final class EarnedPhotoSetsTest {

    private static final String OWN = "dungeontrain__enchiridion.say_cheese.png";
    private static final String IN_ALBUM = "dungeontrain__enchiridion.most_wanted/minecraft__husk.png";

    @TempDir
    Path root;

    private void write(String name, String content) throws IOException {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private String read(int set, String name) throws IOException {
        return Files.readString(EarnedPhotoSets.dir(root, set).resolve(name));
    }

    @Test
    @DisplayName("each reset makes a new set; the same photo taken again overwrites nothing")
    void archivesTwice() throws IOException {
        write(OWN, "first");
        write(IN_ALBUM, "first husk");
        assertEquals(1, EarnedPhotoSets.archive(root, false));
        assertFalse(Files.exists(root.resolve(OWN)), "the current set starts empty");

        write(OWN, "second");
        write(IN_ALBUM, "second husk");
        assertEquals(2, EarnedPhotoSets.archive(root, false));

        assertEquals(List.of(2, 1), EarnedPhotoSets.earlier(root), "newest first");
        assertEquals("first", read(1, OWN));
        assertEquals("first husk", read(1, IN_ALBUM));
        assertEquals("second", read(2, OWN));
        assertEquals("second husk", read(2, IN_ALBUM));
    }

    @Test
    @DisplayName("nothing to put away makes no set, unless a photo is still on its way")
    void emptySet() {
        assertEquals(EarnedPhotoSets.NOW, EarnedPhotoSets.archive(root, false));
        assertTrue(EarnedPhotoSets.earlier(root).isEmpty());
        assertEquals(1, EarnedPhotoSets.archive(root, true));
    }

    @Test
    @DisplayName("sets sort by number, and anything else in the folder is ignored")
    void order() throws IOException {
        for (String n : List.of("2", "10", "1", "notes")) Files.createDirectories(root.resolve("sets").resolve(n));
        assertEquals(List.of(10, 2, 1), EarnedPhotoSets.earlier(root));
    }

    @Test
    @DisplayName("the album opens on the first page with a photo, and the arrows stop at the ends")
    void pages() {
        var id = ResourceLocation.parse("minecraft:husk");
        var empty = new EarnedPhotoAlbumScreen.Page(null, List.of(new EarnedPhotos.Entry(null, null)),
            EarnedPhotoAlbumScreen.Kind.ENTITY, Map.of());
        var full = new EarnedPhotoAlbumScreen.Page(null, List.of(new EarnedPhotos.Entry(id, root)),
            EarnedPhotoAlbumScreen.Kind.ENTITY, Map.of());
        assertEquals(1, EarnedPhotoAlbumScreen.firstWithPhotos(List.of(empty, full)));
        assertEquals(0, EarnedPhotoAlbumScreen.firstWithPhotos(List.of(full, full)));
        assertEquals(0, EarnedPhotoAlbumScreen.firstWithPhotos(List.of(empty)));
        assertEquals(0, EarnedPhotoPager.moved(0, -1, 2));
        assertEquals(1, EarnedPhotoPager.moved(1, 1, 2));
        assertEquals("advancements.dungeontrain.enchiridion.say_cheese.title",
            EarnedPhotoPages.titleKey(ResourceLocation.parse("dungeontrain:enchiridion/say_cheese")));
    }
}
