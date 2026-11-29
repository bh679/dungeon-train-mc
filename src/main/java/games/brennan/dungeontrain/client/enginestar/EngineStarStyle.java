package games.brennan.dungeontrain.client.enginestar;

import java.util.Locale;

/**
 * How the Engine Star's stars are painted, switchable live in dev builds
 * ({@link EngineStarStyleCommand}) while the look is chosen. Each says which colours, whether a dark
 * shadow sits behind each star, how the glow (halo and rays) blends and how strong it is, and whether the
 * core has an outline.
 */
public enum EngineStarStyle {

    /** Dark shadow behind each star, added-on glow, true-colour cores. */
    DUSK(Palette.DISTINCT, 2.6, 150, true, 1.0, Outline.NONE),
    /** Pure added-on light, no shadow: brightest at night, washes out by day. */
    GLOW(Palette.DISTINCT, 0, 0, true, 1.0, Outline.NONE),
    /** No glow: crisp coloured dots with a thick dark outline. The easiest to read by day. */
    INK(Palette.DISTINCT, 1.7, 200, true, 0.0, Outline.DARK),
    /** Strong glow and a thin white outline round each core. */
    NEON(Palette.DISTINCT, 2.0, 120, true, 1.6, Outline.WHITE),
    /** As Dusk, in the Perks menu's own softer class colours. */
    PASTEL(Palette.MENU, 2.6, 150, true, 1.0, Outline.NONE),
    /** Each star in its own wide patch of night, so it reads against any sky. */
    PORTHOLE(Palette.DISTINCT, 5.5, 215, true, 1.0, Outline.NONE),
    /** White cores like real stars; the class colour only in the glow, rays and rings. */
    STARLIGHT(Palette.WHITE_CORE, 2.2, 120, true, 1.4, Outline.NONE),
    /** Soft coloured discs blended normally (not added on), with a dark outline: shows on a bright sky. */
    HALO(Palette.DISTINCT, 0, 0, false, 0.8, Outline.DARK);

    /** Where a star's colour comes from. */
    public enum Palette { DISTINCT, MENU, WHITE_CORE }

    /** A ring drawn just outside the core. */
    public enum Outline { NONE, DARK, WHITE }

    final Palette palette;
    final double shadowScale;
    final int shadowAlpha;
    final boolean glowAdditive;
    final double glow;
    final Outline outline;

    EngineStarStyle(Palette palette, double shadowScale, int shadowAlpha, boolean glowAdditive, double glow,
                    Outline outline) {
        this.palette = palette;
        this.shadowScale = shadowScale;
        this.shadowAlpha = shadowAlpha;
        this.glowAdditive = glowAdditive;
        this.glow = glow;
        this.outline = outline;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The style called {@code id}, ignoring case, or null. */
    public static EngineStarStyle byId(String id) {
        for (EngineStarStyle s : values()) if (s.id().equalsIgnoreCase(id)) return s;
        return null;
    }
}
