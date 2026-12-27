package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveState;
import games.brennan.dungeontrain.archivebot.archive.WorldFirsts;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** The LEADERBOARDS program: a paged grid of boards, and one board opened into its own paged list. */
final class ArchiveBoardViews {

    private static final String K = "gui.dungeontrain.archive.";
    private static final int GAP = 4;
    private static final int GRID_ROWS = 2;
    /** Height kept for the Prev / Next line. */
    private static final int PAGER_H = 13;

    /** A box's title above its rows, and the "You" line below them. */
    private static final int TILE_HEAD = 13;
    private static final int TILE_HEAD_TWO_LINES = 18;
    private static final int TILE_FOOT = 11;
    private static final int TILE_ROW = 8;

    private static final int LIST_HEAD = 27;
    static final int LIST_ROW = 9;

    private ArchiveBoardViews() {}

    /** Pages needed for {@code items} at {@code per} a page; never less than one. */
    static int pages(int items, int per) {
        return Math.max(1, (items + per - 1) / Math.max(1, per));
    }

    static int boardsPerPage(int w) {
        return ArchiveViews.columns(w, 110, 3) * GRID_ROWS;
    }

    /** Rows that fit in a grid box {@code boxH} tall under a title {@code head} tall. */
    static int rowsPerBox(int boxH, int head) {
        return Math.max(0, (boxH - head - TILE_FOOT) / TILE_ROW);
    }

    /** Rows of an opened board that fit on a page {@code h} tall. */
    static int rowsPerPage(int h) {
        return Math.max(1, (h - LIST_HEAD - PAGER_H) / LIST_ROW);
    }

    /** As {@link #rowsPerPage(int)}, less the room a world firsts board keeps above its rows. */
    static int rowsPerPage(int h, ArchiveState.Board b) {
        return Math.max(1, (h - LIST_HEAD - ArchiveFirstsViews.listHead(b) - ArchiveFirstsViews.listFoot(b) - PAGER_H) / LIST_ROW);
    }

    // ---- the grid -------------------------------------------------------------------------------

    static void grid(ArchiveCanvas c, int x, int y, int w, int h, List<ArchiveState.Board> boards, int page,
                     IntConsumer turn, Consumer<ArchiveState.Board> open) {
        if (boards.isEmpty()) {
            c.centredFit(ArchiveCanvas.tr(K + "boards.none"), x + w / 2, y + h / 2 - 4, 1f, w - 4, ArchiveCanvas.MID);
            return;
        }
        int per = boardsPerPage(w);
        int cols = per / GRID_ROWS;
        int pages = pages(boards.size(), per);
        int gridH = pages > 1 ? h - PAGER_H : h;
        int bw = (w - GAP * (cols - 1)) / cols;
        int bh = (gridH - GAP * (GRID_ROWS - 1)) / GRID_ROWS;
        int first = Math.floorMod(page, pages) * per;
        for (int i = 0; i < per && first + i < boards.size(); i++) {
            box(c, x + (i % cols) * (bw + GAP), y + (i / cols) * (bh + GAP), bw, bh, boards.get(first + i), open);
        }
        pager(c, x, y + h, w, page, pages, turn);
    }

    private static void box(ArchiveCanvas c, int x, int y, int w, int h, ArchiveState.Board b,
                            Consumer<ArchiveState.Board> open) {
        c.box(x, y, w, h, c.hovered(x, y, w, h) ? ArchiveCanvas.AMBER : ArchiveCanvas.SHADOW);
        c.click(x, y, w, h, () -> open.accept(b));
        int head = boxTitle(c, title(b), x + 3, y + 3, w - 6);
        int n = Math.min(b.top().size(), rowsPerBox(h, head));
        boolean firsts = ArchiveFirstsViews.is(b);
        boolean ranked = WorldFirsts.PLAYERS.equals(b.id()) || !firsts;
        for (int r = 0; r < n; r++) {
            if (ranked) row(c, x + 2, y + head + r * TILE_ROW, w - 4, TILE_ROW, 0.7f, b.top().get(r));
            else ArchiveFirstsViews.tileRow(c, x + 2, y + head + r * TILE_ROW, w - 4, TILE_ROW, 0.7f, b, b.top().get(r));
        }
        c.fitted(firsts ? ArchiveFirstsViews.foot(b) : you(b), x + 3, y + h - 9, 0.65f, w - 6, ArchiveCanvas.DIM);
    }

    /** The title on one line, or on two smaller ones when it is too long. Returns the height above the rows. */
    private static int boxTitle(ArchiveCanvas c, String title, int x, int y, int w) {
        float one = c.fitScale(title, 0.75f, w);
        if (one >= 0.55f && c.width(title, one) <= w) {
            c.text(title, x, y, one, ArchiveCanvas.MID);
            return TILE_HEAD;
        }
        float two = 0.65f;
        while (two > 0.45f && c.lines(title, two, w) > 2) two -= 0.05f;
        c.wrapped(title, x, y, two, w, 2, ArchiveCanvas.MID);
        return TILE_HEAD_TWO_LINES;
    }

    // ---- one board ------------------------------------------------------------------------------

    static void list(ArchiveCanvas c, int x, int y, int w, int h, ArchiveState.Board b, int page,
                     IntConsumer turn, Runnable back, Consumer<ArchiveState.Board> open) {
        int backW = c.button("\u2039 " + ArchiveCanvas.tr("gui.back"), x, y, 0.7f, back);
        boolean firsts = ArchiveFirstsViews.is(b);
        boolean ranked = WorldFirsts.PLAYERS.equals(b.id()) || !firsts;
        String you = ranked ? you(b) : ArchiveFirstsViews.you(b);
        int room = w - backW - 8;
        float s = c.fitScale(you, 0.7f, room);
        c.text(you, x + w - c.width(you, s), y + 2, s, ArchiveCanvas.DIM);
        c.fitted(ArchiveFirstsViews.isItem(b) || ArchiveFirstsViews.isHistory(b) ? ArchiveFirstsViews.itemTitle(b) : title(b), x, y + 15, 0.85f, w, ArchiveCanvas.MID);
        if (ArchiveFirstsViews.listHead(b) > 0) ArchiveFirstsViews.head(c, x, y + LIST_HEAD, w, b);
        int top = y + LIST_HEAD + ArchiveFirstsViews.listHead(b);
        int per = rowsPerPage(h, b);
        int pages = pages(b.top().size(), per);
        int first = Math.floorMod(page, pages) * per;
        for (int i = 0; i < per && first + i < b.top().size(); i++) {
            if (ranked) row(c, x, top + i * LIST_ROW, w, LIST_ROW, 0.8f, b.top().get(first + i));
            else ArchiveFirstsViews.listRow(c, x, top + i * LIST_ROW, w, LIST_ROW, 0.8f, b, b.top().get(first + i), open);
        }
        if (ArchiveFirstsViews.isHistory(b)) ArchiveFirstsViews.foot(c, x, y + h - (pages > 1 ? PAGER_H : 0), w, b, open);
        pager(c, x, y + h, w, page, pages, turn);
    }

    // ---- shared pieces --------------------------------------------------------------------------

    /** "3. Name ..... 205"; the reader's own row is drawn dark on amber. */
    private static void row(ArchiveCanvas c, int x, int y, int w, int rh, float scale, ArchiveState.Row row) {
        int colour = row.you() ? ArchiveCanvas.CRT : ArchiveCanvas.AMBER;
        if (row.you()) c.fill(x, y - 1, w, rh, ArchiveCanvas.AMBER);
        int sw = c.width(row.score(), scale);
        c.fitted(row.place() + ". " + row.name(), x + 1, y, scale, w - 6 - sw, colour);
        c.text(row.score(), x + w - 1 - sw, y, scale, colour);
    }

    /** "‹ Previous   Page 2 of 7   Next ›" along the bottom edge {@code bottom}; nothing for a single page. */
    private static void pager(ArchiveCanvas c, int x, int bottom, int w, int page, int pages, IntConsumer turn) {
        if (pages <= 1) return;
        float s = 0.7f;
        int y = bottom - c.lineHeight(s) - 4;
        int prevW = c.button(ArchiveCanvas.tr("gui.dungeontrain.credits.prev"), x, y, s, () -> turn.accept(-1));
        String next = ArchiveCanvas.tr("gui.dungeontrain.credits.next");
        int nextW = c.width(next, s) + 8;
        c.button(next, x + w - nextW, y, s, () -> turn.accept(1));
        String text = ArchiveCanvas.tr(K + "reads.page", Math.floorMod(page, pages) + 1, pages);
        c.centredFit(text, x + prevW + (w - prevW - nextW) / 2, y + 2, s, w - prevW - nextW - 8, ArchiveCanvas.DIM);
    }

    /** The board's heading; a one-life or all-lives board's scope is a sentence that takes the heading. */
    private static String title(ArchiveState.Board b) {
        return b.scopeKey().isEmpty() ? ArchiveCanvas.tr(b.headerKey())
            : ArchiveCanvas.tr(b.scopeKey(), Component.translatable(b.headerKey()));
    }

    private static String you(ArchiveState.Board b) {
        return b.yourRank() > 0 ? ArchiveCanvas.tr(K + "boards.you", b.yourRank(), b.yourScore())
            : ArchiveCanvas.tr(K + "boards.you_none");
    }
}
