package games.brennan.dungeontrain.client.oldtextures;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Which picture in an old build is which modern block texture: Dungeon Train's own table for one
 * {@link OldTextureEra}, read from {@code assets/dungeontrain/old_textures/<era>.json}.
 *
 * <p>The builds up to Beta keep every block in one 256 × 256 sheet of 16-pixel tiles
 * ({@code terrain.png}); {@link #tiles} names the tile, counted left to right then top to bottom.
 * Release 1.12 has a file per texture under its old name; {@link #files} names the file. A modern
 * texture missing from both did not exist in that build and keeps its modern look.</p>
 *
 * @param sheet     the sheet's path inside the build, or {@code null} for a build with a file per texture
 * @param prefix    folder of the per-texture files inside the build (unused for a sheet)
 * @param tiles     modern texture name → tile index, 0 to 255
 * @param files     modern texture name → old file name, no extension
 * @param untinted  textures the build painted in their final colour, so the biome tint is left off
 * @param hidden    modern overlay textures the build had no counterpart for, not drawn at all
 * @param version   a digest of the table, so changing it cuts the textures again
 */
public record OldTextureTable(String sheet, String prefix, Map<String, Integer> tiles, Map<String, String> files,
                              Set<String> untinted, Set<String> hidden, String version) {

    /** Tiles across and down the old sheet. */
    public static final int SHEET_TILES = 16;
    /** Pixels along one side of a tile. */
    public static final int TILE_PIXELS = 16;

    /** True for a build whose textures are tiles of one sheet. */
    public boolean isSheet() {
        return sheet != null;
    }

    /** Every modern texture this build has a picture for. */
    public Set<String> names() {
        return isSheet() ? tiles.keySet() : files.keySet();
    }

    /** Read the bundled table for {@code era}. */
    public static OldTextureTable load(OldTextureEra era) throws IOException {
        String path = "/assets/dungeontrain/old_textures/" + era.token() + ".json";
        try (InputStream in = OldTextureTable.class.getResourceAsStream(path)) {
            if (in == null) throw new IOException("Missing old texture table " + path);
            return parse(in.readAllBytes());
        }
    }

    /** Parse a table; throws {@link IOException} on anything malformed, so a bad table is never half used. */
    public static OldTextureTable parse(byte[] json) throws IOException {
        try {
            JsonObject root = JsonParser.parseString(new String(json, StandardCharsets.UTF_8)).getAsJsonObject();
            boolean isSheet = "sheet".equals(root.get("source").getAsString());
            Map<String, Integer> tiles = new LinkedHashMap<>();
            Map<String, String> files = new LinkedHashMap<>();
            if (isSheet) {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("tiles").entrySet()) {
                    int tile = e.getValue().getAsInt();
                    if (tile < 0 || tile >= SHEET_TILES * SHEET_TILES) {
                        throw new IOException("Tile out of range for " + e.getKey() + ": " + tile);
                    }
                    tiles.put(checkedName(e.getKey()), tile);
                }
            } else {
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("files").entrySet()) {
                    files.put(checkedName(e.getKey()), checkedName(e.getValue().getAsString()));
                }
            }
            return new OldTextureTable(
                    isSheet ? root.get("file").getAsString() : null,
                    isSheet ? "" : root.get("prefix").getAsString(),
                    Map.copyOf(tiles), Map.copyOf(files),
                    names(root, "untinted"), names(root, "hidden"), digest(json));
        } catch (RuntimeException e) {
            throw new IOException("Malformed old texture table", e);
        }
    }

    private static Set<String> names(JsonObject root, String key) throws IOException {
        Set<String> out = new HashSet<>();
        if (root.has(key)) {
            for (JsonElement e : root.getAsJsonArray(key)) out.add(checkedName(e.getAsString()));
        }
        return Set.copyOf(out);
    }

    /** A texture name becomes a file name, so it may hold nothing but a plain resource-path word. */
    private static String checkedName(String name) throws IOException {
        if (!name.matches("[a-z0-9_]+")) throw new IOException("Bad texture name: " + name);
        return name;
    }

    private static String digest(byte[] json) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(json));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 is required of every Java runtime", e);
        }
    }
}
