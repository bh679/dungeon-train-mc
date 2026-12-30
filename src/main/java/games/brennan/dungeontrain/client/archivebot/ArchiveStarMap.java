package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeonperks.client.perks.PerkNames;
import games.brennan.dungeonperks.perks.PerkTree;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The perk constellation on the archive screen, in its amber: every star where the perk sky has it, the
 * player's own lit and clickable. Opens on the player's stars; the corner button shows the whole tree, the
 * wheel zooms and a drag moves it.
 */
final class ArchiveStarMap {

    private static final int PAD = 9;
    private static final int CORNER = 10;
    private static final float NAME = 0.5f;
    /** Names show once stars are this far apart. */
    private static final double NAME_ZOOM = 0.3;
    private static final int MIN_HIT = 7;

    private ArchiveStarView view;
    private boolean whole;
    private int x;
    private int y;
    private int w;
    private int h;

    /** Back to the player's own stars, next time it is drawn. */
    void reset() {
        view = null;
        whole = false;
    }

    private boolean inside(double mx, double my) {
        return view != null && mx >= x && mx < x + w && my >= y && my < y + h;
    }

    void scroll(double mx, double my, double by) {
        if (!inside(mx, my) || by == 0) return;
        double factor = by > 0 ? ArchiveStarView.STEP : 1 / ArchiveStarView.STEP;
        view = view.zoomed(factor, mx - x - w / 2.0, my - y - h / 2.0, PerkTree.SIZE);
    }

    boolean drag(double mx, double my, double dx, double dy) {
        if (!inside(mx, my)) return false;
        view = view.dragged(dx, dy, PerkTree.SIZE);
        return true;
    }

    /** The size a lit star is drawn at. */
    static int litSize(double zoom) {
        return Math.max(3, Math.min(9, (int) Math.round(zoom * 26) | 1));
    }

    private ArchiveStarView fitted(PerkTree tree, ArchiveReverseModel model) {
        List<double[]> points = new ArrayList<>();
        points.add(new double[] {tree.root().x(), tree.root().y()});
        for (PerkTree.Perk p : whole ? tree.perks() : model.perks()) points.add(new double[] {p.x(), p.y()});
        return ArchiveStarView.fit(points, w, h, whole ? 2 : PAD);
    }

    void paint(ArchiveCanvas c, int atX, int atY, int width, int height, PerkTree tree, ArchiveReverseModel model,
               String selected, Consumer<String> pick) {
        boolean resized = width != w || height != h;
        x = atX;
        y = atY;
        w = width;
        h = height;
        if (view == null || resized) view = fitted(tree, model);
        Predicate<String> unlocked = id -> model.unlocks().getOrDefault(id, 0) > 0;
        Predicate<PerkTree.Perk> shown = p -> p.isRoot() || tree.classRevealed(p.cls(), unlocked);
        c.g.enableScissor(x, y, x + w, y + h);
        links(c, tree, model, shown);
        for (PerkTree.Perk p : tree.perks()) {
            if (shown.test(p) && (p.isRoot() || model.level(p.id()) <= 0)) unlit(c, p);
        }
        for (PerkTree.Perk p : model.perks()) lit(c, p, model, p.id().equals(selected), pick);
        names(c, model, selected);
        c.g.disableScissor();
        corner(c, tree, model);
    }

    private int px(PerkTree.Perk p) {
        return x + w / 2 + (int) Math.round(view.sx(p.x()));
    }

    private int py(PerkTree.Perk p) {
        return y + h / 2 + (int) Math.round(view.sy(p.y()));
    }

    /** Only the solid lines: they are the ones unlocks travel along. */
    private void links(ArchiveCanvas c, PerkTree tree, ArchiveReverseModel model, Predicate<PerkTree.Perk> shown) {
        Predicate<String> held = id -> PerkTree.ROOT.equals(id) || model.level(id) > 0;
        Map<Boolean, List<PerkTree.Link>> byLit = tree.links().stream()
            .filter(l -> tree.carriesUnlock(l, id -> model.level(id) > 0))
            .collect(java.util.stream.Collectors.partitioningBy(l -> held.test(l.a()) && held.test(l.b())));
        for (boolean lit : new boolean[] {false, true}) {
            for (PerkTree.Link l : byLit.get(lit)) {
                PerkTree.Perk a = tree.perk(l.a()).orElse(null);
                PerkTree.Perk b = tree.perk(l.b()).orElse(null);
                if (a == null || b == null || !shown.test(a) || !shown.test(b)) continue;
                c.link(px(a), py(a), px(b), py(b), lit ? 1f : 0.5f, lit ? ArchiveCanvas.MID : ArchiveCanvas.LOCKED);
            }
        }
    }

    private void unlit(ArchiveCanvas c, PerkTree.Perk p) {
        int s = p.isRoot() ? litSize(view.zoom()) : Math.max(1, litSize(view.zoom()) / 3);
        c.roundedFill(px(p) - s / 2, py(p) - s / 2, s, s, s / 2, p.isRoot() ? ArchiveCanvas.MID : ArchiveCanvas.SHADOW);
    }

    private void lit(ArchiveCanvas c, PerkTree.Perk p, ArchiveReverseModel model, boolean selected, Consumer<String> pick) {
        int s = litSize(view.zoom());
        int sx = px(p);
        int sy = py(p);
        int hit = Math.max(MIN_HIT, s + 2);
        boolean on = inside(sx, sy);
        boolean hot = on && c.hovered(sx - hit / 2, sy - hit / 2, hit, hit);
        int colour = model.free(p.id()) ? ArchiveCanvas.AMBER : ArchiveCanvas.SHADOW;
        c.roundedFill(sx - s / 2, sy - s / 2, s, s, s / 2, colour);
        String level = String.valueOf(model.level(p.id()));
        if (s >= 7 && c.width(level, NAME) <= s) c.centred(level, sx + 1, sy - 2, NAME, ArchiveCanvas.CRT);
        if (selected || hot) c.box(sx - s / 2 - 2, sy - s / 2 - 2, s + 4, s + 4, selected ? 0xFFFFE08A : ArchiveCanvas.MID);
        if (on) c.click(sx - hit / 2, sy - hit / 2, hit, hit, () -> pick.accept(p.id()));
    }

    /** The selected star's name first, then as many of the others as fit without touching. */
    private void names(ArchiveCanvas c, ArchiveReverseModel model, String selected) {
        if (view.zoom() < NAME_ZOOM) return;
        List<int[]> taken = new ArrayList<>();
        List<PerkTree.Perk> order = new ArrayList<>(model.perks());
        order.sort(java.util.Comparator.comparing(p -> !p.id().equals(selected)));
        for (PerkTree.Perk p : order) {
            String name = ArchiveCanvas.upper(PerkNames.perk(p));
            int nw = c.width(name, NAME);
            int nh = c.lineHeight(NAME);
            int nx = px(p) - nw / 2;
            int ny = py(p) + litSize(view.zoom()) / 2 + 3;
            if (taken.stream().anyMatch(t -> nx < t[2] && nx + nw > t[0] && ny < t[3] && ny + nh > t[1])) continue;
            taken.add(new int[] {nx - 2, ny - 1, nx + nw + 2, ny + nh + 1});
            c.text(name, nx, ny, NAME, model.free(p.id()) ? ArchiveCanvas.MID : ArchiveCanvas.SHADOW);
        }
    }

    /** The corner button: "-" for the whole tree, "+" for the player's own stars. */
    private void corner(ArchiveCanvas c, PerkTree tree, ArchiveReverseModel model) {
        int bx = x + w - CORNER;
        int by = y + h - CORNER;
        boolean hot = c.hovered(bx, by, CORNER, CORNER);
        c.fill(bx, by, CORNER, CORNER, hot ? ArchiveCanvas.AMBER : ArchiveCanvas.CRT);
        c.box(bx, by, CORNER, CORNER, ArchiveCanvas.AMBER);
        int ink = hot ? ArchiveCanvas.CRT : ArchiveCanvas.AMBER;
        c.fill(bx + 3, by + 4, 4, 2, ink);
        if (whole) c.fill(bx + 4, by + 3, 2, 4, ink);
        c.click(bx, by, CORNER, CORNER, () -> {
            whole = !whole;
            view = fitted(tree, model);
        });
    }
}
