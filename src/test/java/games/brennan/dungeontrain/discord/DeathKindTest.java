package games.brennan.dungeontrain.discord;

import games.brennan.dungeontrain.RepoPaths;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The one word for how a player died, and whether every language's gravestone fits on a sign. */
class DeathKindTest {

    private static final Path LANG = RepoPaths.resources().resolve("assets/dungeontrain/lang");
    /** What {@code SignBlockEntityGraveWidthMixin} gives a gravestone line. */
    private static final int BOARD = 96;

    @Test
    void damageTypesMapToKinds() {
        assertEquals(DeathKind.FELL, DeathKind.ofMessageId("fall"));
        assertEquals(DeathKind.VOID, DeathKind.ofMessageId("outOfWorld"));
        assertEquals(DeathKind.FIRE, DeathKind.ofMessageId("onFire"));
        assertEquals(DeathKind.BLOWN_UP, DeathKind.ofMessageId("explosion.player"));
        assertEquals(DeathKind.LEFT, DeathKind.ofMessageId("dungeontrain.walked_away"));
        assertEquals(DeathKind.KILLED, DeathKind.ofMessageId("mob"));
        assertEquals(DeathKind.KILLED, DeathKind.ofMessageId("somemod.eaten"));
    }

    @Test
    void idsRoundTrip() {
        for (DeathKind kind : DeathKind.values()) assertEquals(kind, DeathKind.byId(kind.id()).orElseThrow());
        assertTrue(DeathKind.byId("nonsense").isEmpty());
        assertTrue(DeathKind.isLangKey(DeathKind.FELL.langKey()));
        assertFalse(DeathKind.isLangKey("gui.dungeontrain.grave.date"));
    }

    @Test
    void reportCarriesTheLife() {
        JsonObject body = new JsonObject();
        DeathReporter.addLife(body, DeathKind.VOID, 1000L, 5000L);
        assertEquals("{\"kind\":\"void\",\"startedAt\":1000,\"endedAt\":5000}", body.toString());
        JsonObject unknown = new JsonObject();
        DeathReporter.addLife(unknown, DeathKind.FELL, 0L, 5000L);
        assertFalse(unknown.has("startedAt"));
    }

    @Test
    @DisplayName("Every death line, and the widest date, fits a gravestone in every language")
    void everyLanguageFits() throws IOException {
        Map<Integer, Integer> glyphs = glyphWidths();
        try (Stream<Path> files = Files.list(LANG)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                JsonObject lang = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                for (DeathKind kind : DeathKind.values()) {
                    if (kind == DeathKind.LEFT) continue;
                    assertFits(file, glyphs, lang.get(kind.langKey()).getAsString());
                }
                for (int month = 1; month <= 12; month++) {
                    assertFits(file, glyphs, lang.get("gui.dungeontrain.grave.date").getAsString()
                        .replace("%1$s", "28").replace("%2$s", lang.get("gui.dungeontrain.grave.month." + month).getAsString())
                        .replace("%3$s", "26").replace("%4$s", "20:58"));
                }
            }
        }
    }

    private static void assertFits(Path file, Map<Integer, Integer> glyphs, String line) {
        int width = line.codePoints().map(c -> glyphs.getOrDefault(c, unifontWidth(c))).sum();
        assertTrue(width <= BOARD, file.getFileName() + ": '" + line + "' is " + width + " px wide");
    }

    /** Glyphs outside Minecraft's own pictures come from Unifont: 16 pixels at half size for CJK, else 8. */
    private static int unifontWidth(int c) {
        return Character.UnicodeBlock.of(c) == Character.UnicodeBlock.THAI ? 5 : 9;
    }

    /** Advance of each glyph in Minecraft's font pictures, measured the way BitmapProvider does. */
    private static Map<Integer, Integer> glyphWidths() throws IOException {
        Map<Integer, Integer> out = new HashMap<>();
        out.put((int) ' ', 4);
        try (InputStream in = resource("font/include/default.json")) {
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (JsonElement el : root.getAsJsonArray("providers")) {
                JsonObject provider = el.getAsJsonObject();
                if (!"bitmap".equals(provider.get("type").getAsString())) continue;
                measure(provider, out);
            }
        }
        return out;
    }

    private static void measure(JsonObject provider, Map<Integer, Integer> out) throws IOException {
        BufferedImage image;
        try (InputStream in = resource("textures/" + provider.get("file").getAsString().replace("minecraft:", ""))) {
            image = ImageIO.read(in);
        }
        List<String> rows = provider.getAsJsonArray("chars").asList().stream().map(JsonElement::getAsString).toList();
        int height = provider.has("height") ? provider.get("height").getAsInt() : 8;
        int cellH = image.getHeight() / rows.size();
        for (int row = 0; row < rows.size(); row++) {
            int[] codes = rows.get(row).codePoints().toArray();
            int cellW = image.getWidth() / codes.length;
            for (int col = 0; col < codes.length; col++) {
                if (codes[col] == 0) continue;
                int ink = ink(image, col * cellW, row * cellH, cellW, cellH);
                out.putIfAbsent(codes[col], (int) (0.5 + ink * ((float) height / cellH)) + 1);
            }
        }
    }

    private static int ink(BufferedImage image, int x0, int y0, int w, int h) {
        for (int x = w - 1; x >= 0; x--) {
            for (int y = 0; y < h; y++) if ((image.getRGB(x0 + x, y0 + y) >>> 24) != 0) return x + 1;
        }
        return 0;
    }

    private static InputStream resource(String path) {
        InputStream in = DeathKindTest.class.getClassLoader().getResourceAsStream("assets/minecraft/" + path);
        assertTrue(in != null, "Minecraft's " + path + " is not on the test classpath");
        return in;
    }
}
