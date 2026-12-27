package games.brennan.dungeontrain.client.oldtextures;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The folder the cut textures are kept in, laid out as a resource pack so the game's own loader picks
 * them up ({@link OldTexturePack}):
 *
 * <pre>
 * &lt;root&gt;/pack.mcmeta
 * &lt;root&gt;/assets/dungeontrain/textures/block/old/&lt;era&gt;/&lt;modern texture name&gt;.png
 * &lt;root&gt;/&lt;era&gt;.done        the build and table the era was cut from
 * </pre>
 *
 * <p>Anything under {@code textures/block} joins the block atlas by vanilla's own rule, so a cut texture
 * becomes the sprite {@code dungeontrain:block/old/<era>/<name>} with no atlas file of ours.</p>
 */
public final class OldTextureStore {

    /** Sprite path prefix of every cut texture, under the {@code dungeontrain} namespace. */
    public static final String SPRITE_PREFIX = "block/old/";

    /** Resource pack format of Minecraft 1.21.1. */
    private static final int PACK_FORMAT = 34;

    private final Path root;

    public OldTextureStore(Path root) {
        this.root = root;
    }

    public Path root() {
        return root;
    }

    /** Create the folder and its {@code pack.mcmeta}, so the pack is readable even while empty. */
    public void prepare() throws IOException {
        Files.createDirectories(root);
        Path meta = root.resolve("pack.mcmeta");
        if (!Files.exists(meta)) {
            String json = "{\"pack\":{\"pack_format\":" + PACK_FORMAT
                    + ",\"description\":\"Dungeon Train old version textures\"}}";
            Files.writeString(meta, json, StandardCharsets.UTF_8);
        }
    }

    /** True once {@code era} has been cut from the pinned build with the current table. */
    public boolean isDone(OldTextureEra era, OldTextureTable table) {
        try {
            return Files.readString(marker(era), StandardCharsets.UTF_8).equals(stamp(era, table));
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Replace {@code era}'s textures with {@code pictures} and mark it done. The pictures are written to a
     * side folder first and moved into place whole, so a run stopped halfway leaves the era not done
     * instead of half cut.
     */
    public void save(OldTextureEra era, OldTextureTable table, Map<String, byte[]> pictures) throws IOException {
        prepare();
        Path live = eraDir(era);
        Path staging = root.resolve(era.token() + ".tmp");
        deleteTree(staging);
        Files.createDirectories(staging);
        for (Map.Entry<String, byte[]> e : pictures.entrySet()) {
            Files.write(staging.resolve(e.getKey() + ".png"), e.getValue());
        }
        Files.deleteIfExists(marker(era));
        deleteTree(live);
        Files.createDirectories(live.getParent());
        Files.move(staging, live, StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(marker(era), stamp(era, table), StandardCharsets.UTF_8);
    }

    Path eraDir(OldTextureEra era) {
        return root.resolve("assets/dungeontrain/textures").resolve(SPRITE_PREFIX + era.token());
    }

    private Path marker(OldTextureEra era) {
        return root.resolve(era.token() + ".done");
    }

    private static String stamp(OldTextureEra era, OldTextureTable table) {
        return era.sha1() + ":" + table.version();
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }
}
