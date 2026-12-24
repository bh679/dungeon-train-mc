package games.brennan.dungeontrain.client.oldtextures;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cuts made-up builds: no Mojang file is used or needed by these tests. */
class OldTextureCutterTest {

    private static final int RED = 0xFFFF0000;
    private static final int CLEAR = 0x00000000;

    @Test
    void aTileIsCutFromItsPlaceOnTheSheet() throws IOException {
        BufferedImage sheet = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        // Tile 19 is column 3, row 1: pixels x 48..63, y 16..31.
        for (int y = 16; y < 32; y++) for (int x = 48; x < 64; x++) sheet.setRGB(x, y, RED);
        byte[] build = zip(Map.of("terrain.png", png(sheet), "net/minecraft/Some.class", new byte[] {1, 2, 3}));
        OldTextureTable table = table("{\"source\":\"sheet\",\"file\":\"terrain.png\",\"tiles\":{\"gravel\":19,\"stone\":1}}");

        Map<String, byte[]> cut = OldTextureCutter.cut(build, table);

        assertEquals(2, cut.size());
        BufferedImage gravel = ImageIO.read(new ByteArrayInputStream(cut.get("gravel")));
        assertEquals(16, gravel.getWidth());
        assertEquals(16, gravel.getHeight());
        assertEquals(RED, gravel.getRGB(0, 0));
        assertEquals(RED, gravel.getRGB(15, 15));
        // Empty tiles stay see-through, as flowers and saplings need.
        assertEquals(CLEAR, ImageIO.read(new ByteArrayInputStream(cut.get("stone"))).getRGB(8, 8));
    }

    @Test
    void aBuildWithoutTheSheetOrWithAnotherSizeIsRefused() throws IOException {
        OldTextureTable table = table("{\"source\":\"sheet\",\"file\":\"terrain.png\",\"tiles\":{\"stone\":1}}");
        assertThrows(IOException.class, () -> OldTextureCutter.cut(zip(Map.of("other.png", new byte[] {1})), table));
        byte[] small = zip(Map.of("terrain.png", png(new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB))));
        assertThrows(IOException.class, () -> OldTextureCutter.cut(small, table));
    }

    @Test
    void filesArePickedByOldNameAndAnimatedStripsAreLeftOut() throws IOException {
        byte[] still = png(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB));
        byte[] strip = png(new BufferedImage(16, 512, BufferedImage.TYPE_INT_ARGB));
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("assets/minecraft/textures/blocks/grass_top.png", still);
        entries.put("assets/minecraft/textures/blocks/sea_lantern.png", strip);
        entries.put("assets/minecraft/textures/items/apple.png", still);
        OldTextureTable table = table("{\"source\":\"files\",\"prefix\":\"assets/minecraft/textures/blocks/\","
                + "\"files\":{\"grass_block_top\":\"grass_top\",\"sea_lantern\":\"sea_lantern\",\"stone\":\"stone\"}}");

        Map<String, byte[]> cut = OldTextureCutter.cut(zip(entries), table);

        assertEquals(1, cut.size());
        assertTrue(cut.containsKey("grass_block_top"));
    }

    @Test
    void aSavedEraIsDoneUntilItsTableChanges(@TempDir Path dir) throws IOException {
        OldTextureStore store = new OldTextureStore(dir.resolve("old_textures"));
        OldTextureTable table = table("{\"source\":\"sheet\",\"file\":\"terrain.png\",\"tiles\":{\"stone\":1}}");
        assertFalse(store.isDone(OldTextureEra.BETA, table));

        store.save(OldTextureEra.BETA, table, Map.of("stone", new byte[] {9}));

        assertTrue(store.isDone(OldTextureEra.BETA, table));
        assertFalse(store.isDone(OldTextureEra.ALPHA, table));
        assertTrue(Files.exists(dir.resolve("old_textures/pack.mcmeta")));
        assertTrue(Files.exists(dir.resolve("old_textures/assets/dungeontrain/textures/block/old/beta/stone.png")));
        OldTextureTable changed = table("{\"source\":\"sheet\",\"file\":\"terrain.png\",\"tiles\":{\"stone\":2}}");
        assertFalse(store.isDone(OldTextureEra.BETA, changed));

        // Saving again replaces the era whole: a texture dropped from the table does not linger.
        store.save(OldTextureEra.BETA, changed, Map.of("dirt", new byte[] {9}));
        assertFalse(Files.exists(dir.resolve("old_textures/assets/dungeontrain/textures/block/old/beta/stone.png")));
        assertTrue(Files.exists(dir.resolve("old_textures/assets/dungeontrain/textures/block/old/beta/dirt.png")));
    }

    @Test
    void anAtlasCoordinateKeepsItsPlaceInTheNewSprite() {
        assertEquals(0.50F, OldTextureSprites.move(0.10F, 0.10F, 0.20F, 0.50F, 0.70F), 1e-6F);
        assertEquals(0.70F, OldTextureSprites.move(0.20F, 0.10F, 0.20F, 0.50F, 0.70F), 1e-6F);
        assertEquals(0.60F, OldTextureSprites.move(0.15F, 0.10F, 0.20F, 0.50F, 0.70F), 1e-6F);
        assertEquals(0.50F, OldTextureSprites.move(0.30F, 0.10F, 0.10F, 0.50F, 0.70F), 1e-6F);
    }

    @Test
    void theHashIsPlainSha1() {
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d",
                OldTextureDownload.sha1("abc".getBytes(StandardCharsets.UTF_8)));
    }

    private static OldTextureTable table(String json) throws IOException {
        return OldTextureTable.parse(json.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(e.getKey()));
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
