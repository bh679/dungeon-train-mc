package games.brennan.dungeontrain.client;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Recolours the tab-complete star frame with the colours the active resource pack gives vanilla's
 * challenge frame, so a pack that restyles the advancement frames (a dark menu pack, say) restyles
 * the star too. Pure: images are row-major packed pixel arrays in any one channel order, as long as
 * all three images use the same order and alpha sits in the top byte.
 *
 * <p>The star template is drawn in vanilla's palette. Each template colour is mapped to the colour
 * the pack paints where vanilla's own challenge frame uses that colour (the most common opaque pack
 * pixel there). With vanilla's frame as the pack's, every colour maps to itself, so the output is
 * the template unchanged. A pack frame bigger than vanilla's (an HD pack) is sampled at the centre
 * of each scaled pixel; any other size mismatch is refused.</p>
 */
public final class StarFrameRecolour {

    /** A square-or-not packed-pixel image. */
    public record Image(int width, int height, int[] pixels) {
        public Image {
            if (width <= 0 || height <= 0 || pixels == null || pixels.length != width * height) {
                throw new IllegalArgumentException("bad image " + width + "x" + height);
            }
        }

        int at(int x, int y) {
            return pixels[y * width + x];
        }
    }

    private StarFrameRecolour() {}

    /**
     * The recoloured star, or empty when the pack frame's size is not a whole multiple of vanilla's
     * (the caller then keeps the template).
     */
    public static Optional<Image> recolour(Image template, Image vanillaFrame, Image packFrame) {
        Optional<Integer> scale = scale(vanillaFrame, packFrame);
        if (scale.isEmpty()) return Optional.empty();
        Map<Integer, Integer> palette = palette(template, vanillaFrame, packFrame, scale.get());
        int[] out = new int[template.pixels().length];
        for (int i = 0; i < out.length; i++) {
            int c = template.pixels()[i];
            out[i] = opaque(c) ? palette.getOrDefault(c, c) : c;
        }
        return Optional.of(new Image(template.width(), template.height(), out));
    }

    /** Whole-number scale from vanilla's frame to the pack's, if there is one. */
    static Optional<Integer> scale(Image vanillaFrame, Image packFrame) {
        if (packFrame.width() % vanillaFrame.width() != 0 || packFrame.height() % vanillaFrame.height() != 0) {
            return Optional.empty();
        }
        int sx = packFrame.width() / vanillaFrame.width();
        int sy = packFrame.height() / vanillaFrame.height();
        return sx == sy ? Optional.of(sx) : Optional.empty();
    }

    /** Template colour → pack colour, for every template colour vanilla's frame also uses. */
    static Map<Integer, Integer> palette(Image template, Image vanillaFrame, Image packFrame, int scale) {
        Map<Integer, Map<Integer, Integer>> votes = new HashMap<>();
        for (int c : template.pixels()) {
            if (opaque(c)) votes.putIfAbsent(c, new HashMap<>());
        }
        for (int y = 0; y < vanillaFrame.height(); y++) {
            for (int x = 0; x < vanillaFrame.width(); x++) {
                Map<Integer, Integer> tally = votes.get(vanillaFrame.at(x, y));
                if (tally == null) continue;
                int sample = packFrame.at(x * scale + scale / 2, y * scale + scale / 2);
                if (opaque(sample)) tally.merge(sample, 1, Integer::sum);
            }
        }
        Map<Integer, Integer> palette = new HashMap<>();
        votes.forEach((colour, tally) -> mostCommon(tally).ifPresent(m -> palette.put(colour, m)));
        return palette;
    }

    /** The most common key; ties go to the smaller colour value so the result is deterministic. */
    private static Optional<Integer> mostCommon(Map<Integer, Integer> tally) {
        return tally.entrySet().stream()
            .max((a, b) -> a.getValue().equals(b.getValue())
                ? Integer.compare(b.getKey(), a.getKey())
                : Integer.compare(a.getValue(), b.getValue()))
            .map(Map.Entry::getKey);
    }

    private static boolean opaque(int pixel) {
        return (pixel >>> 24) != 0;
    }
}
