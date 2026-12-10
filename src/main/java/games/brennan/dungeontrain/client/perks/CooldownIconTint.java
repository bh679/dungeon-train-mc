package games.brennan.dungeontrain.client.perks;

/**
 * The colour maths behind the perk cooldown icons ({@link PerkCooldownIcons}), on plain ARGB ints so it
 * can be tested without a game: a class-colour tint that keeps the source's shading, and a hue swap
 * that turns a red heart pink while keeping its white shine.
 */
final class CooldownIconTint {

    private CooldownIconTint() {}

    /** Recolours by brightness: dark pixels stay dark, bright ones take {@code rgb}, the brightest go past it. */
    static int tint(int argb, int rgb) {
        int a = argb >>> 24;
        if (a == 0) return argb;
        double lum = (0.299 * red(argb) + 0.587 * green(argb) + 0.114 * blue(argb)) / 255.0;
        double f = Math.min(1.6, lum * 1.5);
        return pack(a, scale(red(rgb), f), scale(green(rgb), f), scale(blue(rgb), f));
    }

    /** Swaps a saturated colour for {@code rgb} at the same strength, keeping any white mixed into it. */
    static int recolour(int argb, int rgb) {
        int a = argb >>> 24;
        if (a == 0) return argb;
        int r = red(argb), g = green(argb), b = blue(argb);
        double strength = Math.max(r, Math.max(g, b)) / 255.0;
        double white = Math.min(g, b) / 255.0;
        return pack(a, mix(red(rgb), strength, white), mix(green(rgb), strength, white), mix(blue(rgb), strength, white));
    }

    private static int mix(int channel, double strength, double white) {
        double base = channel * strength;
        return clamp((int) (base + (255 - base) * white));
    }

    private static int scale(int channel, double f) {
        return clamp((int) (channel * f));
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    static int red(int argb) { return (argb >> 16) & 0xFF; }
    static int green(int argb) { return (argb >> 8) & 0xFF; }
    static int blue(int argb) { return argb & 0xFF; }

    static int pack(int a, int r, int g, int b) {
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
