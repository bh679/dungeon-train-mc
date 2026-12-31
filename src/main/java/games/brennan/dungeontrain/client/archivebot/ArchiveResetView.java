package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveProgram;
import games.brennan.dungeontrain.archivebot.archive.ArchiveResetItem;
import games.brennan.dungeontrain.archivebot.archive.ArchiveResetPrice;
import games.brennan.dungeontrain.archivebot.archive.ArchiveState;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.function.IntConsumer;

/** The RESET PERKS program: the price and what is handed in, "are you sure?", and the result. */
final class ArchiveResetView {

    private static final float FOOT_TEXT = 0.7f;
    private static final String K = "gui.dungeontrain.archive.reset.";
    private static final int ROW = 8;
    /** Space above the list (title, apples, the books heading) and below it (the hint and the button). */
    private static final int LIST_TOP = 45;
    private static final int FOOT = 25;
    /** The "are you sure?" and result pages: the title's height, the gap above the buttons, a button, the body's scale. */
    static final int TITLE = 22;
    static final int GAP = 6;
    static final int BUTTON = 12;
    private static final float BODY = 0.85f;
    /** Body scales tried in turn, largest first, until the whole text fits. */
    private static final float[] BODY_SCALES = {BODY, 0.7f, 0.6f};

    private ArchiveResetView() {}

    /** Lines of the book list that fit a page {@code h} tall. */
    static int linesPerPage(int h) {
        return Math.max(1, (h - LIST_TOP - FOOT) / ROW);
    }

    static int pages(ArchiveState.Reset r, int h) {
        return ArchiveBoardViews.pages(r.lines().size(), linesPerPage(h));
    }

    // ---- the price ------------------------------------------------------------------------------

    static void price(ArchiveCanvas c, int x, int y, int w, int h, ArchiveState.Reset r, int page,
                      IntConsumer turn, Runnable reset, Runnable back) {
        c.fitted(ArchiveCanvas.tr("gui.dungeontrain.archive.reverse.card_all"), x, y + 1, 1.2f, (int) (w * 0.55f), ArchiveCanvas.AMBER);
        String used = ArchiveCanvas.tr(K + "used", r.used());
        float us = c.fitScale(used, 0.7f, (int) (w * 0.42f));
        c.text(used, x + w - c.width(used, us), y + 3, us, ArchiveCanvas.MID);
        apples(c, x, y + 16, w, r);
        int pages = pages(r, h);
        int p = Math.floorMod(page, pages);
        booksHeading(c, x, y + 34, w, r, p, pages, turn);
        int per = linesPerPage(h);
        List<ArchiveResetPrice.Line> lines = r.lines();
        for (int i = 0; i < per && p * per + i < lines.size(); i++) {
            int index = p * per + i;
            int rowY = y + LIST_TOP + i * ROW;
            // Every other row gets a faint band, so the eye can follow a name across to its count.
            if (index % 2 == 1) c.fill(x, rowY - 1, w, ROW, ArchiveCanvas.FAINT);
            line(c, x, rowY, w, lines.get(index));
        }
        c.fitted(ArchiveCanvas.tr(K + (r.paid() ? "paid" : "give")), x, y + h - 21, 0.6f, w, ArchiveCanvas.MID);
        String no = "< " + ArchiveCanvas.tr("gui.back");
        int noW = c.width(no, FOOT_TEXT) + 8;
        c.button(no, x, y + h - c.lineHeight(FOOT_TEXT) - 4, FOOT_TEXT, back);
        button(c, x + w, y + h, w - noW - 4, r.paid(), reset);
    }

    /** Whether there is a price to pay now. If not, {@link #closed} says why. */
    static boolean open(ArchiveState.Reset r) {
        return !r.offRecord() && !r.booked() && r.used() > 0;
    }

    /** The program with nothing to pay for: Free Play, a reset already booked, or no perks yet. */
    static void closed(ArchiveCanvas c, int x, int y, int w, int h, ArchiveState.Reset r) {
        heading(c, x, y, w, r);
        String why = ArchiveCanvas.tr(K + (r.offRecord() ? "free_play" : r.booked() ? "booked" : "none"));
        c.wrapped(why, x + 4, y + h / 2 - 8, 0.85f, w - 8, 3, ArchiveCanvas.MID);
    }

    /** RESET PERKS and the points used, across the top. */
    static void heading(ArchiveCanvas c, int x, int y, int w, ArchiveState.Reset r) {
        c.fitted(ArchiveViews.name(ArchiveProgram.RESET_PERKS), x, y + 1, 1.2f, (int) (w * 0.55f), ArchiveCanvas.AMBER);
        String used = ArchiveCanvas.tr(K + "used", r.used());
        float us = c.fitScale(used, 0.7f, (int) (w * 0.42f));
        c.text(used, x + w - c.width(used, us), y + 3, us, ArchiveCanvas.MID);
    }

    private static void apples(ArchiveCanvas c, int x, int y, int w, ArchiveState.Reset r) {
        String count = r.apples() + " / " + r.applesNeed();
        int cw = c.width(count, 0.7f);
        c.fitted(ArchiveCanvas.tr(K + "apples"), x, y, 0.7f, w - cw - 4, ArchiveCanvas.AMBER);
        c.text(count, x + w - cw, y, 0.7f, r.apples() >= r.applesNeed() ? ArchiveCanvas.AMBER : ArchiveCanvas.MID);
        c.box(x, y + 8, w, 5, ArchiveCanvas.SHADOW);
        float part = r.applesNeed() <= 0 ? 0 : Math.min(1f, r.apples() / (float) r.applesNeed());
        c.fill(x + 1, y + 9, (int) ((w - 2) * part), 3, ArchiveCanvas.AMBER);
    }

    /** "BOOKS   < 1/2 >   3 / 28" in bold over a rule; the arrows only when the list needs more than one page. */
    private static void booksHeading(ArchiveCanvas c, int x, int y, int w, ArchiveState.Reset r, int page, int pages,
                                     IntConsumer turn) {
        float s = 0.7f;
        // Bold, with a rule under it, so the books read as their own section below the apples.
        c.boldText(ArchiveCanvas.tr(K + "books"), x, y, s, ArchiveCanvas.AMBER);
        String count = r.booksDone() + " / " + r.booksNeed();
        c.boldText(count, x + w - c.boldWidth(count, s), y, s,
            r.booksDone() >= r.booksNeed() ? ArchiveCanvas.AMBER : ArchiveCanvas.MID);
        c.fill(x, y + c.lineHeight(s) + 2, w, 1, ArchiveCanvas.SHADOW);
        if (pages <= 1) return;
        String at = (page + 1) + "/" + pages;
        int atW = c.width(at, s);
        int left = x + w / 2 - atW / 2;
        c.text(at, left, y, s, ArchiveCanvas.DIM);
        arrow(c, "<", left - 9, y, s, () -> turn.accept(-1));
        arrow(c, ">", left + atW + 5, y, s, () -> turn.accept(1));
    }

    private static void arrow(ArchiveCanvas c, String glyph, int x, int y, float s, Runnable action) {
        boolean hot = c.hovered(x - 3, y - 2, 10, 10);
        c.text(glyph, x, y, s, hot ? 0xFFFFE08A : ArchiveCanvas.AMBER);
        c.click(x - 3, y - 2, 10, 10, action);
    }

    private static void line(ArchiveCanvas c, int x, int y, int w, ArchiveResetPrice.Line l) {
        boolean done = l.have() >= l.amount();
        int colour = done ? ArchiveCanvas.DIM : ArchiveCanvas.AMBER;
        c.box(x + 1, y, 5, 5, colour);
        if (done) c.fill(x + 2, y + 1, 3, 3, colour);
        String count = l.have() + " / " + l.amount();
        int cw = c.width(count, 0.65f);
        c.text(count, x + w - cw, y, 0.65f, colour);
        c.fitted(label(l.item()), x + 10, y, 0.65f, w - cw - 16, colour);
    }

    /** RESET PERKS along the bottom edge {@code bottom}: a button once paid, greyed out until then. */
    private static void button(ArchiveCanvas c, int right, int bottom, int maxW, boolean paid, Runnable reset) {
        String label = ArchiveViews.name(ArchiveProgram.RESET_PERKS);
        float scale = c.fitScale(label, FOOT_TEXT, maxW - 8);
        int bw = c.width(label, scale) + 8;
        int bh = c.lineHeight(scale) + 4;
        int x = right - bw;
        if (paid) {
            c.button(label, x, bottom - bh, scale, reset);
            return;
        }
        c.box(x, bottom - bh, bw, bh, ArchiveCanvas.SHADOW);
        c.text(label, x + 4, bottom - bh + 2, scale, ArchiveCanvas.SHADOW);
    }

    /** A line's name: vanilla's own for plain items, ours for the kinds of signed book. */
    private static String label(ArchiveResetItem item) {
        Item plain = switch (item) {
            case QUILL -> Items.WRITABLE_BOOK;
            case BOOK -> Items.BOOK;
            case INK -> Items.INK_SAC;
            case GLOW -> Items.GLOW_INK_SAC;
            case PAPER -> Items.PAPER;
            case LEATHER -> Items.LEATHER;
            default -> null;
        };
        return plain == null ? ArchiveCanvas.tr(K + "item." + item.id())
            : ArchiveCanvas.upper(plain.getDescription().getString());
    }

    // ---- are you sure? --------------------------------------------------------------------------

    /** Top of a centred title, body and button block {@code bodyH} tall in its body; never above the page. */
    static int blockTop(int y, int h, int bodyH) {
        return y + Math.max(0, (h - TITLE - bodyH - GAP - BUTTON) / 2);
    }

    /** Body lines a page {@code h} tall has room for between the title and the buttons; at least one. */
    static int bodyLinesThatFit(int h, int lineStep) {
        return Math.max(1, (h - TITLE - GAP - BUTTON) / Math.max(1, lineStep));
    }

    /**
     * A title and its wrapped body, centred as one block with the buttons that follow, so a long line (or a
     * long language) pushes the buttons down instead of being cut off.
     *
     * @return the y of the buttons
     */
    private static int titled(ArchiveCanvas c, int x, int y, int w, int h, String title, String body) {
        int maxW = w * 4 / 5;
        float scale = BODY;
        int step = c.lineHeight(scale) + 1;
        // A language whose text runs past the page gets smaller letters before it loses its last line.
        for (float s : BODY_SCALES) {
            scale = s;
            step = c.lineHeight(s) + 1;
            if (c.lines(body, s, maxW) <= bodyLinesThatFit(h, step)) break;
        }
        int lines = Math.min(c.lines(body, scale, maxW), bodyLinesThatFit(h, step));
        int top = blockTop(y, h, lines * step);
        c.centredFit(title, x + w / 2, top, 2f, w - 4, ArchiveCanvas.AMBER);
        c.wrapped(body, x + w / 10, top + TITLE, scale, maxW, lines, ArchiveCanvas.MID);
        return top + TITLE + lines * step + GAP;
    }

    static void confirm(ArchiveCanvas c, int x, int y, int w, int h, int points, Runnable back, Runnable reset) {
        ask(c, x, y, w, h, ArchiveCanvas.tr(K + "confirm"), ArchiveCanvas.tr(K + "confirm.body", points),
            ArchiveCanvas.tr(K + "confirm.yes"), back, reset);
    }

    /** "Are you sure?": a title, what will happen, Back and {@code yes}. */
    static void ask(ArchiveCanvas c, int x, int y, int w, int h, String title, String body, String yes,
                    Runnable back, Runnable run) {
        int cx = x + w / 2;
        int by = titled(c, x, y, w, h, title, body);
        String no = "< " + ArchiveCanvas.tr("gui.back");
        int bx = cx - (c.width(no, BODY) + c.width(yes, BODY) + 26) / 2;
        bx += c.button(no, bx, by, BODY, back) + 10;
        c.button(yes, bx, by, BODY, run);
    }

    // ---- done -----------------------------------------------------------------------------------

    static void done(ArchiveCanvas c, int x, int y, int w, int h, int points, Runnable home) {
        tell(c, x, y, w, h, ArchiveCanvas.tr(K + "done"), ArchiveCanvas.tr(K + "done.body"),
            "< " + ArchiveCanvas.tr("gui.dungeontrain.archive.home"), home);
    }

    /** A result page: a title, what happened, and one button. */
    static void tell(ArchiveCanvas c, int x, int y, int w, int h, String title, String body, String label, Runnable run) {
        int by = titled(c, x, y, w, h, title, body);
        c.button(label, x + w / 2 - (c.width(label, BODY) + 8) / 2, by, BODY, run);
    }
}
