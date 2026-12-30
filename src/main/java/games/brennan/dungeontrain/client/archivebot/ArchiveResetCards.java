package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveReversals;
import games.brennan.dungeontrain.archivebot.archive.ArchiveState;

import java.util.List;

/** The start of the RESET PERKS program: two big cards, one level at a time or everything at once. */
final class ArchiveResetCards {

    private static final String K = "gui.dungeontrain.archive.reverse.";
    private static final int TOP = 17;
    private static final int GAP = 5;
    private static final int PAD = 4;
    /** Narrower than this and the cards stack. */
    private static final int SIDE_BY_SIDE = 110;
    private static final int PIPS = 4;
    private static final int TITLE_LINES = 4;
    private static final float PRICE = 0.6f;
    private static final float[] TITLE_SCALES = {1f, 0.85f, 0.7f, 0.6f, 0.5f};

    private ArchiveResetCards() {}

    static void paint(ArchiveCanvas c, int x, int y, int w, int h, ArchiveState.Reset r, Runnable one, Runnable all) {
        ArchiveResetView.heading(c, x, y, w, r);
        int booked = r.reversals().size();
        int foot = booked > 0 ? c.lineHeight(PRICE) * 2 + 4 : 0;
        int top = y + TOP;
        int room = h - TOP - foot;
        boolean row = w >= SIDE_BY_SIDE;
        int cw = row ? (w - GAP) / 2 : w;
        int ch = row ? room : (room - GAP) / 2;
        String apples = ArchiveCanvas.tr("gui.dungeontrain.archive.reset.apples") + ": ";
        String books = ArchiveCanvas.tr("gui.dungeontrain.archive.reset.books") + ": ";
        card(c, x, top, cw, ch, ArchiveCanvas.tr(K + "card_one"), PIPS - 1, List.of(apples + ArchiveReversals.APPLES), one);
        card(c, row ? x + cw + GAP : x, row ? top : top + ch + GAP, cw, ch, ArchiveCanvas.tr(K + "card_all"), 0,
            List.of(apples + r.applesNeed(), books + r.booksNeed()), all);
        if (booked > 0) {
            c.wrapped(ArchiveCanvas.tr(K + "booked", booked), x, y + h - foot + 4, PRICE, w, 2, ArchiveCanvas.MID);
        }
    }

    /** A card: pips showing how much is left afterwards, its title, and its price along the bottom. */
    private static void card(ArchiveCanvas c, int x, int y, int w, int h, String title, int pipsLeft, List<String> price,
                             Runnable action) {
        boolean hot = c.hovered(x, y, w, h);
        if (hot) c.fill(x, y, w, h, ArchiveCanvas.FAINT);
        c.box(x, y, w, h, ArchiveCanvas.AMBER);
        c.box(x + 1, y + 1, w - 2, h - 2, hot ? ArchiveCanvas.AMBER : ArchiveCanvas.SHADOW);
        int inner = w - PAD * 2;
        int priceStep = c.lineHeight(PRICE) + 1;
        int priceTop = y + h - PAD - price.size() * priceStep;
        for (int i = 0; i < price.size(); i++) {
            c.centredFit(price.get(i), x + w / 2, priceTop + i * priceStep, PRICE, inner, ArchiveCanvas.MID);
        }
        float scale = titleScale(c, title, inner);
        List<net.minecraft.util.FormattedCharSequence> lines = c.split(title, scale, inner);
        int n = Math.min(TITLE_LINES, lines.size());
        int step = c.lineHeight(scale) + 1;
        int pip = 5;
        int ty = y + centredTop(h, pip + 5 + n * step - 1, priceTop - y);
        ArchivePips.draw(c, x + w / 2 - ArchivePips.width(PIPS, pip) / 2, ty, pip, PIPS, pipsLeft, ArchiveCanvas.AMBER);
        for (int i = 0; i < n; i++) c.line(lines.get(i), x + w / 2, ty + pip + 5 + i * step, scale, ArchiveCanvas.AMBER);
        c.click(x, y, w, h, action);
    }

    /**
     * Where the pips and title start, from the card's top: in the middle of the whole card, however many price
     * lines are under them, and higher only when they would touch the price.
     */
    static int centredTop(int cardH, int blockH, int priceTop) {
        return Math.max(PAD, Math.min((cardH - blockH) / 2, priceTop - 2 - blockH));
    }

    /** The largest scale at which no word is cut and the title takes at most {@link #TITLE_LINES} lines. */
    private static float titleScale(ArchiveCanvas c, String title, int w) {
        for (float s : TITLE_SCALES) {
            boolean whole = true;
            for (String word : title.split(" ")) whole &= c.width(word, s) <= w;
            if (whole && c.lines(title, s, w) <= TITLE_LINES) return s;
        }
        return TITLE_SCALES[TITLE_SCALES.length - 1];
    }
}
