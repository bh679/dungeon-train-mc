package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkTree;

/** The web page's colours and star sizes (perks.css / perks.js), in one place. */
public final class SkyPalette {

    private SkyPalette() {}

    public static final int BG = 0xFF070B16;
    public static final int FG = 0xFFE8E4D6;
    public static final int MUTED = 0xFF8E94A8;
    public static final int LINE = 0xFF2A3350;
    public static final int GOLD = 0xFFE4B95A;
    public static final int PANEL = 0xF0111A30;
    /** Perk names on the sky are drawn at this scale so more of them fit. */
    public static final float NAME_SCALE = 0.6F;
    public static final int LOCKED_GREY = 0xFF8E94A8;

    /** Core radius by tier (index 1..3), editor units. */
    public static final double[] CORE = {0, 3.8, 5.5, 6.5};
    /** Halo radius by tier, editor units. */
    public static final double[] HALO = {0, 7.0, 9.5, 11.0};
    /** Floor core radius by tier, GUI px, so the fit view still reads. */
    public static final double[] FLOOR_CORE = {0, 2.5, 3.5, 4.5};
    /** The Engine is a tier-1-sized dot: no bigger than the perks around it. */
    public static final double ROOT_CORE = CORE[1], ROOT_HALO = HALO[1], ROOT_FLOOR_CORE = FLOOR_CORE[1];
    public static final double TIER3_DOT = 2;
    public static final double RING_OFFSET = 1.5, RING_WIDTH = 2.6, RING_GAP = 0.3;
    /** Segments in a full ring: one loop is {@link games.brennan.dungeontrain.perks.PerkRing#LOOP} levels. */
    public static final int RING_SLOTS = games.brennan.dungeontrain.perks.PerkRing.LOOP;
    /** A moon (one per full five levels): radius and gap outside the ring, editor units. */
    public static final double MOON_RADIUS = 1.4, MOON_GAP = 1.6;
    /** A big moon (one per full fifty levels) is this much wider than a moon. */
    public static final double BIG_MOON_SCALE = 1.8;
    /** A fifty draws as a star whose points reach this far past its moon's radius. */
    public static final double FIFTY_STAR_REACH = 1.2;
    /** Hit radius, editor units, and its floor in GUI px. */
    public static final double HIT = 20, ROOT_HIT = HIT, HIT_FLOOR = 8;
    /** Chord control point: midpoint pushed this much from the centre. */
    public static final double CHORD_BULGE = 1.18;

    public static int classColour(PerkTree tree, PerkTree.Perk p) {
        if (p.isRoot() || p.cls() == null) return GOLD;
        return tree.perkClass(p.cls()).map(PerkTree.PerkClass::colour).orElse(0xFF888888);
    }

    /** Scale a web radius by zoom with a GUI-px floor. */
    public static double scaled(double units, double zoom, double floor) {
        return Math.max(units * zoom, floor);
    }

    public static double coreRadius(PerkTree.Perk p, double zoom) {
        return p.isRoot() ? scaled(ROOT_CORE, zoom, ROOT_FLOOR_CORE) : scaled(CORE[p.tier()], zoom, FLOOR_CORE[p.tier()]);
    }

    /** Halo radius keeps the web ratio to the (possibly floored) core. */
    public static double haloRadius(PerkTree.Perk p, double zoom) {
        double core = coreRadius(p, zoom);
        return p.isRoot() ? core * ROOT_HALO / ROOT_CORE : core * HALO[p.tier()] / CORE[p.tier()];
    }

    public static double hitRadius(PerkTree.Perk p, double zoom) {
        return scaled(p.isRoot() ? ROOT_HIT : HIT, zoom, HIT_FLOOR);
    }
}
