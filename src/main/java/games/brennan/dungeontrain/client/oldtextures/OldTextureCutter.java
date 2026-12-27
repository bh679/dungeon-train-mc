package games.brennan.dungeontrain.client.oldtextures;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Cuts the block textures out of an old Minecraft build held in memory.
 *
 * <p>The build is only ever read as a zip, from a byte array: it is never written to disk and no class
 * in it is ever loaded. What comes out is PNG pictures, named for the modern texture each stands in for.</p>
 */
public final class OldTextureCutter {

    /** The biggest picture read out of a build; the sheet is 65 KB and a block texture a few hundred bytes. */
    private static final int MAX_ENTRY_BYTES = 4 * 1024 * 1024;

    private OldTextureCutter() {}

    /**
     * The textures {@code table} names, cut from {@code build}: modern texture name → PNG bytes. A texture
     * the build turns out not to hold is left out, so that block keeps its modern look.
     */
    public static Map<String, byte[]> cut(byte[] build, OldTextureTable table) throws IOException {
        return table.isSheet() ? cutSheet(build, table) : pickFiles(build, table);
    }

    private static Map<String, byte[]> cutSheet(byte[] build, OldTextureTable table) throws IOException {
        byte[] png = readEntries(build, Map.of(table.sheet(), "sheet")).get("sheet");
        if (png == null) throw new IOException("No " + table.sheet() + " in the build");
        BufferedImage sheet = ImageIO.read(new ByteArrayInputStream(png));
        int side = OldTextureTable.SHEET_TILES * OldTextureTable.TILE_PIXELS;
        if (sheet == null || sheet.getWidth() != side || sheet.getHeight() != side) {
            throw new IOException("Unexpected sheet size in the build");
        }
        Map<String, byte[]> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : table.tiles().entrySet()) {
            out.put(e.getKey(), encode(tile(sheet, e.getValue())));
        }
        return out;
    }

    /** One tile of the sheet as its own picture, transparency kept. */
    static BufferedImage tile(BufferedImage sheet, int index) {
        int size = OldTextureTable.TILE_PIXELS;
        int x0 = (index % OldTextureTable.SHEET_TILES) * size;
        int y0 = (index / OldTextureTable.SHEET_TILES) * size;
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                out.setRGB(x, y, sheet.getRGB(x0 + x, y0 + y));
            }
        }
        return out;
    }

    private static Map<String, byte[]> pickFiles(byte[] build, OldTextureTable table) throws IOException {
        Map<String, String> wanted = new HashMap<>();
        // Several modern textures may share one old file, so read by old path and fan out afterwards.
        for (String old : table.files().values()) wanted.put(table.prefix() + old + ".png", old);
        Map<String, byte[]> byOld = readEntries(build, wanted);
        Map<String, byte[]> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : table.files().entrySet()) {
            byte[] png = byOld.get(e.getValue());
            // Animated textures are tall strips with a frame list beside them; only still, square ones are used.
            if (png != null && isSquare(png)) out.put(e.getKey(), png);
        }
        return out;
    }

    private static boolean isSquare(byte[] png) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
            return image != null && image.getWidth() == image.getHeight();
        } catch (IOException e) {
            return false;
        }
    }

    /** The bytes of each wanted zip entry, keyed by the value it was asked for under. */
    private static Map<String, byte[]> readEntries(byte[] build, Map<String, String> wanted) throws IOException {
        Map<String, byte[]> out = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(build))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String key = wanted.get(entry.getName());
                if (key == null || entry.isDirectory()) continue;
                byte[] bytes = zip.readNBytes(MAX_ENTRY_BYTES + 1);
                if (bytes.length > MAX_ENTRY_BYTES) throw new IOException("Oversized picture in the build");
                out.put(key, bytes);
            }
        }
        return out;
    }

    private static byte[] encode(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", out)) throw new IOException("No PNG writer");
        return out.toByteArray();
    }
}
