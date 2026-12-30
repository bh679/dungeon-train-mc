package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeonperks.client.perks.PerkNames;
import games.brennan.dungeonperks.perks.PerkTree;
import games.brennan.dungeonperks.perks.PerkTreeLoader;
import games.brennan.dungeonperks.perks.Perks;
import games.brennan.dungeontrain.archivebot.archive.ArchiveReversals;
import games.brennan.dungeontrain.archivebot.archive.ArchiveState;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The REVERSE ONE POINT menu: the player's perks as tiles or as their constellation, what the selected one
 * would lose and give back, "are you sure?", and the result. The two icons at the top switch the view; the
 * last one picked is remembered ({@link ClientDisplayConfig#isArchiveReverseStars()}).
 */
final class ArchiveReversePane {

    private static final String K = "gui.dungeontrain.archive.reverse.";
    /** Above the perks: the title with the icons, then the apples with the page arrows. */
    static final int TOP = 24;
    /** Under the perks: two lines on the selected one, then the buttons. */
    static final int FOOT = 27;
    static final int TILE_W = 62;
    static final int TILE_H = 22;
    static final int GAP = 2;
    private static final int ICON = 11;
    private static final float SMALL = 0.6f;
    private static final float TINY = 0.5f;
    private static final float BUTTON = 0.7f;
    private static final int PIP = 3;

    private final Consumer<String> send;
    private final ArchiveStarMap stars = new ArchiveStarMap();
    private ArchiveReverseModel model;
    private String selected = "";
    private boolean confirm;
    /** Reversals booked before the one just asked for, until the server answers; -1 when none is under way. */
    private int asked = -1;
    private boolean done;
    private int page;
    private int pages = 1;

    /** @param send asks the server to reverse one level of a perk */
    ArchiveReversePane(Consumer<String> send) {
        this.send = send;
    }

    /** Leaving or opening the menu: nothing asked, back on the first page. */
    void leave() {
        confirm = false;
        done = false;
        asked = -1;
        page = 0;
        selected = "";
        stars.reset();
    }

    void accept(ArchiveState.Reset next) {
        if (asked < 0) return;
        done = next.reversals().size() > asked;
        asked = -1;
    }

    static int columns(int w) {
        return Math.max(1, (w + GAP) / (TILE_W + GAP));
    }

    static int rows(int h) {
        return Math.max(1, (h - TOP - FOOT + GAP) / (TILE_H + GAP));
    }

    void scroll(double mx, double my, double by) {
        if (confirm || done) return;
        if (ClientDisplayConfig.isArchiveReverseStars()) stars.scroll(mx, my, by);
        else turn(by < 0 ? 1 : -1);
    }

    boolean drag(double mx, double my, double dx, double dy) {
        return !confirm && !done && ClientDisplayConfig.isArchiveReverseStars() && stars.drag(mx, my, dx, dy);
    }

    private void turn(int by) {
        page = Math.floorMod(page + by, pages);
    }

    void paint(ArchiveCanvas c, int x, int y, int w, int h, ArchiveState.Reset r, Runnable back) {
        PerkTree tree = PerkTreeLoader.get();
        Map<String, Integer> unlocks = Perks.state(Minecraft.getInstance().player).unlocks();
        if (model == null || !model.isFor(unlocks, r.reversals())) model = ArchiveReverseModel.of(tree, unlocks, r.reversals());
        PerkTree.Perk perk = model.pick(selected);
        if (done) {
            ArchiveResetView.tell(c, x, y, w, h, ArchiveCanvas.tr(K + "done"), ArchiveCanvas.tr(K + "done.body"),
                "< " + ArchiveCanvas.tr("gui.back"), () -> done = false);
            return;
        }
        boolean can = perk != null && model.free(perk.id()) && r.tally() >= ArchiveReversals.APPLES && asked < 0;
        if (confirm && can) {
            int level = model.level(perk.id());
            ArchiveResetView.ask(c, x, y, w, h, ArchiveCanvas.tr(K + "confirm", name(perk)),
                ArchiveCanvas.tr(K + "confirm.body", level, level - 1, perk.unlockCost()), ArchiveCanvas.tr(K + "button"),
                () -> confirm = false, () -> reverse(perk.id(), r));
            return;
        }
        confirm = false;
        boolean map = ClientDisplayConfig.isArchiveReverseStars();
        int bodyH = h - TOP - FOOT;
        if (perk == null) c.wrapped(ArchiveCanvas.tr(K + "none"), x + 4, y + h / 2 - 8, 0.85f, w - 8, 3, ArchiveCanvas.MID);
        else if (map) stars.paint(c, x, y + TOP, w, bodyH, tree, model, perk.id(), id -> selected = id);
        else tiles(c, x, y + TOP, w, h, perk.id());
        heading(c, x, y, w, r, map, !map && perk != null);
        foot(c, x, y + h - FOOT, w, r, perk, can, back);
    }

    private void reverse(String perkId, ArchiveState.Reset r) {
        confirm = false;
        asked = r.reversals().size();
        send.accept(perkId);
    }

    private static String name(PerkTree.Perk p) {
        return ArchiveCanvas.upper(PerkNames.perk(p));
    }

    // ---- top ------------------------------------------------------------------------------------

    private void heading(ArchiveCanvas c, int x, int y, int w, ArchiveState.Reset r, boolean map, boolean paged) {
        int starX = x + w - ICON;
        int tileX = starX - ICON - 2;
        c.fitted(ArchiveCanvas.tr(K + "card_one"), x, y + 2, 1.1f, tileX - x - 4, ArchiveCanvas.AMBER);
        int tileInk = icon(c, tileX, y, !map, false);
        for (int i = 0; i < 4; i++) c.fill(tileX + 2 + (i % 2) * 4, y + 2 + (i / 2) * 4, 3, 3, tileInk);
        int starInk = icon(c, starX, y, map, true);
        c.link(starX + 3, y + 7.5, starX + 5.5, y + 3.5, 0.5f, starInk);
        c.link(starX + 5.5, y + 3.5, starX + 8.5, y + 7, 0.5f, starInk);
        c.fill(starX + 2, y + 7, 2, 2, starInk);
        c.fill(starX + 5, y + 2, 2, 2, starInk);
        c.fill(starX + 7, y + 6, 2, 2, starInk);
        int rowY = y + 15;
        // The icons have no words of their own, so pointing at one says what it is.
        String left = c.hovered(tileX, y, ICON, ICON) ? ArchiveCanvas.tr(K + "tiles")
            : c.hovered(starX, y, ICON, ICON) ? ArchiveCanvas.tr(K + "stars")
            : ArchiveCanvas.tr("gui.dungeontrain.archive.reset.apples") + ": " + r.tally();
        c.fitted(left, x, rowY, SMALL, w * 2 / 3, ArchiveCanvas.MID);
        if (paged && pages > 1) {
            String at = (page + 1) + "/" + pages;
            int right = x + w - 8;
            arrow(c, ">", right, rowY, 1);
            int atX = right - 4 - c.width(at, SMALL);
            c.text(at, atX, rowY, SMALL, ArchiveCanvas.DIM);
            arrow(c, "<", atX - 9, rowY, -1);
        }
    }

    /** A view icon's box, filled when it is the one showing. Returns the colour to draw the icon in. */
    private static int icon(ArchiveCanvas c, int x, int y, boolean on, boolean map) {
        if (on) c.fill(x, y, ICON, ICON, ArchiveCanvas.AMBER);
        else c.box(x, y, ICON, ICON, c.hovered(x, y, ICON, ICON) ? ArchiveCanvas.AMBER : ArchiveCanvas.SHADOW);
        c.click(x, y, ICON, ICON, () -> ClientDisplayConfig.setArchiveReverseStars(map));
        return on ? ArchiveCanvas.CRT : ArchiveCanvas.AMBER;
    }

    private void arrow(ArchiveCanvas c, String glyph, int x, int y, int by) {
        c.text(glyph, x, y, SMALL, c.hovered(x - 3, y - 2, 10, 9) ? 0xFFFFE08A : ArchiveCanvas.AMBER);
        c.click(x - 3, y - 2, 10, 9, () -> turn(by));
    }

    // ---- tiles ----------------------------------------------------------------------------------

    private void tiles(ArchiveCanvas c, int x, int top, int w, int h, String on) {
        int cols = columns(w);
        int per = cols * rows(h);
        List<PerkTree.Perk> perks = model.perks();
        pages = Math.max(1, (perks.size() + per - 1) / per);
        page = Math.min(page, pages - 1);
        int tw = (w - GAP * (cols - 1)) / cols;
        for (int i = 0; i < per && page * per + i < perks.size(); i++) {
            PerkTree.Perk p = perks.get(page * per + i);
            tile(c, x + (i % cols) * (tw + GAP), top + (i / cols) * (TILE_H + GAP), tw, p, p.id().equals(on));
        }
    }

    private void tile(ArchiveCanvas c, int x, int y, int w, PerkTree.Perk p, boolean on) {
        boolean free = model.free(p.id());
        int level = model.level(p.id());
        if (on && free) c.fill(x, y, w, TILE_H, ArchiveCanvas.AMBER);
        else if (on) c.box(x, y, w, TILE_H, ArchiveCanvas.AMBER);
        else {
            boolean hot = c.hovered(x, y, w, TILE_H);
            if (hot) c.fill(x, y, w, TILE_H, ArchiveCanvas.FAINT);
            c.box(x, y, w, TILE_H, hot ? ArchiveCanvas.AMBER : ArchiveCanvas.SHADOW);
        }
        int ink = on && free ? ArchiveCanvas.CRT : free ? ArchiveCanvas.AMBER : ArchiveCanvas.DIM;
        int inner = w - 6;
        clipped(c, name(p), x + 3, y + 3, inner, ink);
        int going = on && free ? 1 : 0;
        if (ArchivePips.width(level, PIP) <= inner) ArchivePips.draw(c, x + 3, y + 10, PIP, level, level - going, ink);
        else c.fitted(ArchiveCanvas.tr(K + "level", level), x + 3, y + 9, TINY, inner, ink);
        String under = free ? ArchiveCanvas.tr(K + "points", p.unlockCost())
            : ArchiveCanvas.tr(K + "needed", name(model.neededBy().get(p.id())));
        clipped(c, under, x + 3, y + 15, inner, ink);
        c.click(x, y, w, TILE_H, () -> selected = p.id());
    }

    /** One small line, cut short with dots when even the smallest letters don't fit. */
    private static void clipped(ArchiveCanvas c, String s, int x, int y, int w, int colour) {
        float scale = c.fitScale(s, SMALL, w);
        String show = s;
        if (c.width(s, scale) > w) {
            while (show.length() > 1 && c.width(show + "...", scale) > w) {
                show = show.substring(0, show.offsetByCodePoints(show.length(), -1));
            }
            show = show.stripTrailing() + "...";
        }
        c.text(show, x, y, scale, colour);
    }

    // ---- foot -----------------------------------------------------------------------------------

    /** What the selected perk loses and gives back, or why it can't, over Back and Reverse. */
    private void foot(ArchiveCanvas c, int x, int y, int w, ArchiveState.Reset r, PerkTree.Perk perk, boolean can, Runnable back) {
        c.fill(x, y + 1, w, 1, ArchiveCanvas.SHADOW);
        if (perk != null) {
            int level = model.level(perk.id());
            c.fitted(model.free(perk.id()) ? name(perk) + "  " + level + " > " + (level - 1) : name(perk), x, y + 4, SMALL, w, ArchiveCanvas.AMBER);
            String what = !model.free(perk.id()) ? ArchiveCanvas.tr(K + "needed", name(model.neededBy().get(perk.id())))
                : r.tally() < ArchiveReversals.APPLES ? ArchiveCanvas.tr(K + "no_apples")
                : ArchiveCanvas.tr(K + "change", perk.unlockCost());
            clipped(c, what, x, y + 10, w, ArchiveCanvas.MID);
        }
        int bh = c.lineHeight(BUTTON) + 4;
        int by = y + FOOT - bh;
        c.button("< " + ArchiveCanvas.tr("gui.back"), x, by, BUTTON, back);
        String label = ArchiveCanvas.tr(K + "button");
        int bw = c.width(label, BUTTON) + 8;
        if (can) {
            c.button(label, x + w - bw, by, BUTTON, () -> {
                selected = perk.id();
                confirm = true;
            });
        } else {
            c.box(x + w - bw, by, bw, bh, ArchiveCanvas.SHADOW);
            c.text(label, x + w - bw + 4, by + 2, BUTTON, ArchiveCanvas.SHADOW);
        }
    }
}
