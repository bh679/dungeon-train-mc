package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.editor.MirrorDefaults;
import games.brennan.dungeontrain.editor.VariantDoc;
import games.brennan.dungeontrain.editor.VariantPick;
import games.brennan.dungeontrain.editor.VariantState;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The warden room holds one warden; its second warden cell only joins in from level 150, on a
 * 20:80 warden-to-nothing roll.
 */
final class WardenRoomContentsTest {

    private static final Path SIDECAR = RepoPaths.resources()
        .resolve("data/dungeontrain/contents/warden.variants.json");
    private static final BlockPos FIRST = new BlockPos(2, 1, 2);
    private static final BlockPos SECOND = new BlockPos(3, 1, 2);
    private static final int ROLLS = 10_000;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static VariantDoc load() throws IOException {
        try (Reader r = Files.newBufferedReader(SIDECAR, StandardCharsets.UTF_8)) {
            return VariantDoc.parse(r, MirrorDefaults.NONE, VariantPick.PLAIN, "contents/warden", "test");
        }
    }

    private static double wardenShare(VariantDoc doc, BlockPos cell, int level) {
        int wardens = 0;
        for (int i = 0; i < ROLLS; i++) {
            VariantState s = doc.resolve(cell, 12345L, i, level);
            if (s != null && s.isMob() && "minecraft:warden".equals(s.entityId().toString())) wardens++;
        }
        return wardens / (double) ROLLS;
    }

    @Test
    @DisplayName("below level 150 the second cell never rolls a warden")
    void noSecondWardenBelow150() throws IOException {
        VariantDoc doc = load();
        assertEquals(0.0, wardenShare(doc, SECOND, 60));
        assertEquals(0.0, wardenShare(doc, SECOND, 149));
    }

    @Test
    @DisplayName("from level 150 the second cell rolls a warden about one time in five")
    void secondWardenOneInFiveFrom150() throws IOException {
        VariantDoc doc = load();
        assertEquals(0.20, wardenShare(doc, SECOND, 150), 0.02);
        assertEquals(0.20, wardenShare(doc, SECOND, 400), 0.02);
    }

    @Test
    @DisplayName("the first cell still almost always holds the warden")
    void firstWardenAtEveryLevel() throws IOException {
        VariantDoc doc = load();
        assertTrue(wardenShare(doc, FIRST, 60) > 0.98);
        assertTrue(wardenShare(doc, FIRST, 150) > 0.98);
    }
}
