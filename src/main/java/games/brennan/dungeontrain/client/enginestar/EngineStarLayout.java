package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.PerkTree;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The perk tree lifted into 3D for the Engine Star: The Engine at the centre, every perk keeping its
 * direction and distance from it on the flat sky ({@code tree.json} x/y), and each class tilted up or down
 * by its own angle, so the classes splay into lobes round a ball. A small fixed jitter per perk (from its
 * id) keeps a class from lying on one flat sheet. Nothing to author: a new perk places itself. A perk's
 * optional {@link PerkTree.Perk#lift() lift} (set in the local 3D editor, {@code scripts/perks/editor/engine-star/})
 * then raises or lowers it, in the same units as x/y; or its {@link PerkTree.Perk#at3d() at3d} gives its 3D place
 * outright, free of the flat map. That editor's {@code layout.js} is this class in
 * JavaScript; {@code EngineStarLayoutFixtureTest} holds the two together.
 *
 * <p>Pure: unit positions, about 1 at the edge of the sky; the renderer scales and spins them.</p>
 */
public final class EngineStarLayout {

    /** The sky's centre-to-edge distance in editor units (half of {@link PerkTree#SIZE} less a margin). */
    static final double EDGE = 290.0;
    /** How far a class tilts at most, radians. */
    static final double CLASS_TILT = 0.9;
    /** Golden-ish step between classes' tilts, so neighbours in the list lean different ways. */
    static final double CLASS_STEP = 2.4;
    /** Spread of the per-perk jitter, radians. */
    static final double JITTER = 0.5;

    private final Map<String, double[]> positions;

    private EngineStarLayout(Map<String, double[]> positions) {
        this.positions = positions;
    }

    public static EngineStarLayout of(PerkTree tree) {
        return of(tree, Map.of());
    }

    /**
     * The tree's layout with some stars placed elsewhere: {@code points} (a player's chosen layout,
     * {@link EngineStarLayouts}) gives perk id to {@code [east, up, south]} in map units; every other perk, and
     * The Engine always, keeps the tree's own place.
     */
    public static EngineStarLayout of(PerkTree tree, Map<String, double[]> points) {
        Map<String, Integer> classIndex = new HashMap<>();
        List<PerkTree.PerkClass> classes = tree.classes();
        for (int i = 0; i < classes.size(); i++) classIndex.put(classes.get(i).id(), i);
        Map<String, double[]> out = new HashMap<>();
        for (PerkTree.Perk p : tree.perks()) {
            double[] own = p.isRoot() ? null : points.get(p.id());
            out.put(p.id(), own != null ? new double[] {own[0] / EDGE, own[1] / EDGE, own[2] / EDGE} : place(p, classIndex));
        }
        return new EngineStarLayout(Map.copyOf(out));
    }

    private static double[] place(PerkTree.Perk p, Map<String, Integer> classIndex) {
        double x = (p.x() - PerkTree.CENTRE) / EDGE;
        double z = (p.y() - PerkTree.CENTRE) / EDGE;
        double r = Math.hypot(x, z);
        if (p.isRoot()) return new double[] {0, 0, 0};
        PerkTree.Point3d own = p.at3d();
        if (own != null) return new double[] {own.east() / EDGE, own.up() / EDGE, own.south() / EDGE};
        double lift = p.lift() / EDGE;
        if (r < 1.0e-6) return new double[] {0, lift, 0};
        double tilt = tilt(p, classIndex);
        double flat = Math.cos(tilt);
        return new double[] {x * flat, r * Math.sin(tilt) + lift, z * flat};
    }

    /** The class's lean plus this perk's own jitter; 0 for a perk with no class. */
    static double tilt(PerkTree.Perk p, Map<String, Integer> classIndex) {
        Integer ci = p.cls() == null ? null : classIndex.get(p.cls());
        if (ci == null) return 0;
        return Math.sin(ci * CLASS_STEP) * CLASS_TILT + (jitter(p.id()) - 0.5) * JITTER;
    }

    /** 0..1, fixed per id (the mockup's hash). */
    static double jitter(String id) {
        int h = 0;
        for (int i = 0; i < id.length(); i++) h = h * 31 + id.charAt(i);
        return Integer.toUnsignedLong(h) % 1000 / 1000.0;
    }

    /** Unit position of {@code perkId}, or null for one not in the tree. A copy: safe to change. */
    public double[] position(String perkId) {
        double[] p = positions.get(perkId);
        return p == null ? null : p.clone();
    }

    public int size() {
        return positions.size();
    }
}
