package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkSolidLinks;
import games.brennan.dungeontrain.perks.PerkTree;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.Set;
import java.util.function.ToDoubleFunction;

/**
 * Lines between stars, the web page's rules: a requirement link is a straight gradient line from
 * A's colour to B's; a chord is a dashed gold quadratic curve bulging away from the Engine, going
 * solid when it was the first way between two active perks ({@link PerkSolidLinks}); a one-way chord marks
 * its target with a small gold circle. Both ends locked greys a link out; both ends active makes it thick
 * and bright. A refused point's way back ({@link PathDenial}) goes red and bright, easing back to its own
 * look. A line fades in with the later of its two stars ({@code perkFade}), so it draws only once both are
 * there.
 */
@OnlyIn(Dist.CLIENT)
final class LinkPainter {

    private LinkPainter() {}

    private static final int RED = 0xFF000000 | PathDenial.RED;

    static void render(GuiGraphics g, PerkTree tree, PerkMenuSnapshot snap, Set<PerkTree.Link> solid,
                       ClassVisibility vis, SkyView view, int w, int h,
                       ToDoubleFunction<PerkTree.Perk> perkFade) {
        double z = view.zoom();
        long now = net.minecraft.Util.getMillis();
        PathDenial denial = PathDenial.current(now);
        SkyDraw.beginBatch(); // every line, dash and ring in one draw
        try {
            renderLinks(g, tree, snap, solid, vis, view, w, h, perkFade, z, now, denial);
        } finally {
            SkyDraw.endBatch();
        }
    }

    private static void renderLinks(GuiGraphics g, PerkTree tree, PerkMenuSnapshot snap, Set<PerkTree.Link> solid,
                                    ClassVisibility vis, SkyView view, int w, int h,
                                    ToDoubleFunction<PerkTree.Perk> perkFade, double z, long now, PathDenial denial) {
        for (PerkTree.Link l : tree.links()) {
            PerkTree.Perk a = tree.perk(l.a()).orElse(null), b = tree.perk(l.b()).orElse(null);
            if (a == null || b == null || vis.hidden(a) || vis.hidden(b)) continue;
            double fade0 = Math.min(perkFade.applyAsDouble(a), perkFade.applyAsDouble(b));
            if (fade0 <= 0) continue;
            double fade = vis.ghost(a) || vis.ghost(b) ? fade0 * 0.4 : fade0;
            PerkMenuSnapshot.StarState sa = snap.stateOf(tree, a.id()), sb = snap.stateOf(tree, b.id());
            boolean locked = isLocked(sa) || isLocked(sb);
            boolean active = sa == PerkMenuSnapshot.StarState.ACTIVE && sb == PerkMenuSnapshot.StarState.ACTIVE;
            // a refused point's way back: red and bright, fading back to its own look
            double red = denial == null ? 0 : denial.red(a.id(), b.id(), now);
            double x1 = view.toScreenX(a.x(), w), y1 = view.toScreenY(a.y(), h);
            double x2 = view.toScreenX(b.x(), w), y2 = view.toScreenY(b.y(), h);
            if (l.kind() == PerkTree.LinkKind.CROSS) {
                double mx = (a.x() + b.x()) / 2, my = (a.y() + b.y()) / 2;
                double cx = view.toScreenX(PerkTree.CENTRE + (mx - PerkTree.CENTRE) * SkyPalette.CHORD_BULGE, w);
                double cy = view.toScreenY(PerkTree.CENTRE + (my - PerkTree.CENTRE) * SkyPalette.CHORD_BULGE, h);
                int colour = SkyDraw.mix(locked ? SkyPalette.LOCKED_GREY : SkyPalette.GOLD, RED, red);
                double alpha = lerp(locked ? 0.18 : active ? 0.9 : 0.36, 0.9, red);
                double width = lerp(active ? 2.2 : Math.max(1.0, 1.0 * z), 2.2, red);
                int argb = SkyDraw.withAlpha(colour, alpha * fade);
                if (dashed(l, active, solid)) {
                    SkyDraw.dashedCurve(g, x1, y1, cx, cy, x2, y2, width, Math.max(2, 3 * z), Math.max(2, 4 * z), argb);
                } else {
                    SkyDraw.curve(g, x1, y1, cx, cy, x2, y2, width, argb);
                }
                if (l.oneWay()) {
                    SkyDraw.ring(g, x2, y2, SkyPalette.scaled(9, z, 5), 1, SkyDraw.withAlpha(colour, 0.6 * fade));
                }
            } else {
                int ca = SkyPalette.classColour(tree, a), cb = SkyPalette.classColour(tree, b);
                double alpha = lerp(locked ? 0.18 : active ? 0.95 : 0.42, 0.95, red);
                double width = lerp(active ? 2.8 : Math.max(1.0, 1.2 * z), 2.8, red);
                // a red class (Knight) goes another colour, or its line wouldn't change
                int flashA = 0xFF000000 | PathDenial.flashRgb(ca), flashB = 0xFF000000 | PathDenial.flashRgb(cb);
                if (locked) { ca = SkyPalette.LOCKED_GREY; cb = SkyPalette.LOCKED_GREY; }
                ca = SkyDraw.mix(ca, flashA, red);
                cb = SkyDraw.mix(cb, flashB, red);
                SkyDraw.line(g, x1, y1, x2, y2, width, SkyDraw.withAlpha(ca, alpha * fade), SkyDraw.withAlpha(cb, alpha * fade));
            }
        }
    }

    /**
     * Whether a link draws as dashes: a chord, unless it went {@code solid} and both its ends hold points
     * ({@code active}). On the death menu the points have drained by the time anything can be unlocked, so
     * every chord is dashed again there: it still carries no unlocks.
     */
    static boolean dashed(PerkTree.Link link, boolean active, Set<PerkTree.Link> solid) {
        return link.kind() == PerkTree.LinkKind.CROSS && !(active && solid.contains(link));
    }

    private static double lerp(double from, double to, double t) {
        return from + (to - from) * t;
    }

    private static boolean isLocked(PerkMenuSnapshot.StarState s) {
        return s == PerkMenuSnapshot.StarState.LOCKED || s == PerkMenuSnapshot.StarState.REACHABLE;
    }
}
