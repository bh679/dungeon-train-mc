package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StarFrameRecolourTest {

    private static final int FILL = 0xFFC6C6C6;
    private static final int LIGHT = 0xFFFFFFFF;
    private static final int OUTLINE = 0xFF000000;
    private static final int CLEAR = 0x00000000;

    /** A 4x4 "vanilla frame": outline ring, light top-left, fill inside. */
    private static StarFrameRecolour.Image vanilla() {
        return new StarFrameRecolour.Image(4, 4, new int[] {
            OUTLINE, OUTLINE, OUTLINE, OUTLINE,
            OUTLINE, LIGHT, FILL, OUTLINE,
            OUTLINE, FILL, FILL, OUTLINE,
            OUTLINE, OUTLINE, OUTLINE, OUTLINE,
        });
    }

    /** A star template in vanilla's palette, a different shape. */
    private static StarFrameRecolour.Image template() {
        return new StarFrameRecolour.Image(4, 4, new int[] {
            CLEAR, OUTLINE, OUTLINE, CLEAR,
            OUTLINE, LIGHT, FILL, OUTLINE,
            OUTLINE, FILL, FILL, OUTLINE,
            CLEAR, OUTLINE, OUTLINE, CLEAR,
        });
    }

    private static StarFrameRecolour.Image recolourPixels(StarFrameRecolour.Image img, int from, int to) {
        int[] px = Arrays.stream(img.pixels()).map(p -> p == from ? to : p).toArray();
        return new StarFrameRecolour.Image(img.width(), img.height(), px);
    }

    @Test
    void vanillaFrameLeavesTemplateUnchanged() {
        Optional<StarFrameRecolour.Image> out = StarFrameRecolour.recolour(template(), vanilla(), vanilla());
        assertTrue(out.isPresent());
        assertArrayEquals(template().pixels(), out.get().pixels());
    }

    @Test
    void darkPackDarkensTheStar() {
        int darkFill = 0xFF4E4E4E;
        int darkLight = 0xFF6A6A6A;
        StarFrameRecolour.Image pack = recolourPixels(recolourPixels(vanilla(), FILL, darkFill), LIGHT, darkLight);
        StarFrameRecolour.Image out = StarFrameRecolour.recolour(template(), vanilla(), pack).orElseThrow();
        StarFrameRecolour.Image expected = recolourPixels(recolourPixels(template(), FILL, darkFill), LIGHT, darkLight);
        assertArrayEquals(expected.pixels(), out.pixels());
    }

    @Test
    void hdPackIsSampledAtScaledPixels() {
        int darkFill = 0xFF303030;
        StarFrameRecolour.Image small = recolourPixels(vanilla(), FILL, darkFill);
        int[] big = new int[8 * 8];
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                big[y * 8 + x] = small.pixels()[(y / 2) * 4 + x / 2];
            }
        }
        StarFrameRecolour.Image pack = new StarFrameRecolour.Image(8, 8, big);
        StarFrameRecolour.Image out = StarFrameRecolour.recolour(template(), vanilla(), pack).orElseThrow();
        assertArrayEquals(recolourPixels(template(), FILL, darkFill).pixels(), out.pixels());
    }

    @Test
    void oddSizedPackIsRefused() {
        StarFrameRecolour.Image pack = new StarFrameRecolour.Image(5, 5, new int[25]);
        assertTrue(StarFrameRecolour.recolour(template(), vanilla(), pack).isEmpty());
    }

    @Test
    void transparentPackPixelsKeepTheTemplateColour() {
        StarFrameRecolour.Image pack = recolourPixels(vanilla(), FILL, CLEAR);
        StarFrameRecolour.Image out = StarFrameRecolour.recolour(template(), vanilla(), pack).orElseThrow();
        assertArrayEquals(template().pixels(), out.pixels());
    }

    /** The real templates only use colours vanilla's real challenge frame uses, so a pack reaches every pixel. */
    @Test
    void realTemplatesShareVanillasPalette() throws IOException {
        Path dir = RepoPaths.root().resolve("src/main/resources/assets/dungeontrain/textures/gui/star_frame");
        for (String state : new String[] {"obtained", "unobtained"}) {
            StarFrameRecolour.Image star = load(dir.resolve("tab_complete_frame_" + state + ".png"));
            int[] vanillaColours = vanillaPalette(state);
            for (int p : star.pixels()) {
                if ((p >>> 24) == 0) continue;
                assertTrue(Arrays.stream(vanillaColours).anyMatch(c -> c == p),
                    state + " star colour " + Integer.toHexString(p) + " is not in vanilla's challenge frame");
            }
        }
    }

    /** Vanilla 1.21.1 challenge_frame_* palettes (outline, fill, light, shadow), ARGB. */
    private static int[] vanillaPalette(String state) {
        return state.equals("obtained")
            ? new int[] {0xFF000000, 0xFF493606, 0xFFAA7E0F, 0xFFB98F2C, 0xFFDBA213}
            : new int[] {0xFF000000, 0xFFC6C6C6, 0xFFFFFFFF, 0xFF555555};
    }

    private static StarFrameRecolour.Image load(Path path) throws IOException {
        BufferedImage img = ImageIO.read(path.toFile());
        int w = img.getWidth();
        int h = img.getHeight();
        return new StarFrameRecolour.Image(w, h, img.getRGB(0, 0, w, h, null, 0, w));
    }

    @Test
    void imageRejectsWrongPixelCount() {
        try {
            new StarFrameRecolour.Image(2, 2, new int[3]);
        } catch (IllegalArgumentException expected) {
            assertEquals("bad image 2x2", expected.getMessage());
            return;
        }
        throw new AssertionError("expected IllegalArgumentException");
    }
}
