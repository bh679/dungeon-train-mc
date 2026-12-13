package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveLadder;
import games.brennan.dungeontrain.archivebot.archive.ArchiveNote;
import games.brennan.dungeontrain.archivebot.archive.ArchiveProgram;
import games.brennan.dungeontrain.archivebot.archive.ArchivePurpose;
import games.brennan.dungeontrain.archivebot.archive.ArchiveState;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** The archive screen's pages, each drawn into the area right of the side menu. */
final class ArchiveViews {

    private static final String K = "gui.dungeontrain.archive.";
    private static final int GAP = 4;

    private ArchiveViews() {}

    static String name(ArchiveProgram p) {
        return ArchiveCanvas.tr(K + "program." + p.id());
    }

    static String desc(ArchiveProgram p) {
        return ArchiveCanvas.tr(K + "program." + p.id() + ".desc");
    }

    /** The real unlock action for {@code p}. */
    static String how(ArchiveProgram p) {
        return switch (p) {
            case ARCHIVE -> ArchiveCanvas.tr(K + "program.archive.how", ArchiveProgram.ARCHIVE_SORTS);
            case BOARD -> ArchiveCanvas.tr(K + "program.board.how", ArchiveProgram.BOARD_SORTS);
            default -> ArchiveCanvas.tr(K + "program." + p.id() + ".how");
        };
    }

    /** Columns for a grid of tiles at least {@code minW} wide in {@code w}, between 1 and {@code max}. */
    static int columns(int w, int minW, int max) {
        return Math.max(1, Math.min(max, (w + GAP) / (minW + GAP)));
    }

    // ---- HOME: every program as a card ---------------------------------------------------------

    static void home(ArchiveCanvas c, int x, int y, int w, int h, Set<ArchiveProgram> unlocked,
                     Consumer<ArchiveProgram> pick) {
        List<ArchiveProgram> all = ArchiveProgram.menu();
        int cols = columns(w, 56, 4);
        int rows = (all.size() + cols - 1) / cols;
        int cw = (w - GAP * (cols - 1)) / cols;
        int ch = (h - GAP * (rows - 1)) / rows;
        for (int i = 0; i < all.size(); i++) {
            ArchiveProgram p = all.get(i);
            card(c, x + (i % cols) * (cw + GAP), y + (i / cols) * (ch + GAP), cw, ch, p,
                ArchiveLadder.state(p, unlocked), () -> pick.accept(p));
        }
    }

    private static void card(ArchiveCanvas c, int x, int y, int w, int h, ArchiveProgram p,
                             ArchiveLadder.State state, Runnable onClick) {
        boolean hot = c.hovered(x, y, w, h);
        int colour = switch (state) {
            case OPEN -> ArchiveCanvas.AMBER;
            case READY -> ArchiveCanvas.MID;
            case LOCKED -> ArchiveCanvas.LOCKED;
        };
        if (hot) c.fill(x, y, w, h, state == ArchiveLadder.State.OPEN ? 0x33FFB000 : 0x22A07212);
        switch (state) {
            case OPEN -> c.box(x, y, w, h, colour);
            case READY -> c.dashedBox(x, y, w, h, colour);
            case LOCKED -> c.box(x, y, w, h, ArchiveCanvas.FAINT);
        }
        int pad = 3;
        float s = Math.min(0.85f, (h - 4) / 20f);
        c.fitted(name(p), x + pad, y + pad, s, w - pad * 2, colour);
        int statusY = y + h - pad - c.lineHeight(s * 0.8f);
        int descLines = (statusY - (y + pad + c.lineHeight(s) + 2)) / (c.lineHeight(0.65f) + 1);
        if (descLines > 0) c.wrapped(desc(p), x + pad, y + pad + c.lineHeight(s) + 2, 0.65f, w - pad * 2, descLines, colour);
        String status = switch (state) {
            case OPEN -> ArchiveCanvas.tr(K + "open");
            case READY -> ArchiveCanvas.tr(K + "ready");
            case LOCKED -> ArchiveCanvas.tr(K + "locked");
        };
        c.fitted(status, x + pad, statusY, s * 0.8f, w - pad * 2,
            switch (state) {
                case OPEN -> ArchiveCanvas.AMBER;
                case READY -> ArchiveCanvas.DIM;
                case LOCKED -> ArchiveCanvas.LOCKED;
            });
        c.click(x, y, w, h, onClick);
    }

    // ---- ACCESS DENIED --------------------------------------------------------------------------

    static void denied(ArchiveCanvas c, int x, int y, int w, int h, ArchiveProgram p,
                       Set<ArchiveProgram> unlocked, Consumer<ArchiveProgram> pick, Runnable home) {
        int cx = x + w / 2;
        int top = y + Math.max(0, h / 2 - 42);
        c.centredFit("C:\\ARCHIVE\\" + name(p).replace(' ', '_'), cx, top, 0.7f, w - 4, ArchiveCanvas.MID);
        c.centredFit(ArchiveCanvas.tr(K + "access_denied"), cx, top + 10, 2f, w - 4, ArchiveCanvas.AMBER);
        c.centredFit(ArchiveCanvas.tr(K + "locked_here"), cx, top + 30, 0.85f, w - 4, ArchiveCanvas.AMBER);

        List<ArchiveProgram> missing = ArchiveLadder.missing(p, unlocked);
        int ly = top + 46;
        String lead = ArchiveCanvas.tr(K + "to_unlock") + " ";
        if (missing.isEmpty()) {
            String line = lead + how(p);
            float s = c.fitScale(line, 0.85f, w - 12);
            int lw = c.width(line, s) + 8;
            c.box(cx - lw / 2, ly - 3, lw, c.lineHeight(s) + 5, ArchiveCanvas.AMBER);
            c.text(line, cx - lw / 2 + 4, ly, s, ArchiveCanvas.AMBER);
        } else {
            String unlock = lead + ArchiveCanvas.tr(K + "unlock") + " ";
            String and = " " + ArchiveCanvas.tr(K + "and") + " ";
            StringBuilder all = new StringBuilder(unlock);
            for (int i = 0; i < missing.size(); i++) all.append(i > 0 ? and : "").append(name(missing.get(i))).append(" >");
            float s = c.fitScale(all.toString(), 0.85f, w - 12);
            int total = c.width(all.toString(), s);
            int lx = cx - total / 2;
            int lh = c.lineHeight(s);
            c.box(lx - 4, ly - 3, total + 8, lh + 5, ArchiveCanvas.AMBER);
            c.text(unlock, lx, ly, s, ArchiveCanvas.AMBER);
            lx += c.width(unlock, s);
            for (int i = 0; i < missing.size(); i++) {
                if (i > 0) {
                    c.text(and, lx, ly, s, ArchiveCanvas.AMBER);
                    lx += c.width(and, s);
                }
                ArchiveProgram target = missing.get(i);
                String link = name(target) + " >";
                int lw = c.width(link, s);
                boolean hot = c.hovered(lx, ly - 1, lw, lh + 2);
                c.text(link, lx, ly, s, hot ? 0xFFFFE08A : ArchiveCanvas.AMBER);
                c.fill(lx, ly + lh, lw, 1, ArchiveCanvas.AMBER);
                c.click(lx, ly - 1, lw, lh + 2, () -> pick.accept(target));
                lx += lw;
            }
        }
        String back = "< " + ArchiveCanvas.tr(K + "home");
        c.button(back, cx - (c.width(back, 0.85f) + 8) / 2, ly + 18, 0.85f, home);
    }

    // ---- NEW PROGRAM UNLOCKED -------------------------------------------------------------------

    static void unlocked(ArchiveCanvas c, int x, int y, int w, int h, ArchiveProgram p, Runnable open, Runnable next) {
        int cx = x + w / 2;
        int top = y + Math.max(0, h / 2 - 44);
        c.centredFit(ArchiveCanvas.tr(K + "unlocked"), cx, top, 0.85f, w - 4, ArchiveCanvas.MID);
        c.centredFit(name(p), cx, top + 12, 2.2f, w - 4, ArchiveCanvas.AMBER);
        c.wrapped(desc(p), x + w / 10, top + 38, 0.85f, w * 4 / 5, 3, ArchiveCanvas.AMBER);
        String run = ArchiveCanvas.tr(K + "open");
        String later = ArchiveCanvas.tr(K + "continue");
        int bw = c.width(run, 0.85f) + c.width(later, 0.85f) + 26;
        int bx = cx - bw / 2;
        bx += c.button(run, bx, top + 70, 0.85f, open) + 10;
        c.button(later, bx, top + 70, 0.85f, next);
    }

    // ---- WHAT IS THIS BOOK FOR? -----------------------------------------------------------------

    static void sort(ArchiveCanvas c, int x, int y, int w, int h, String title, Consumer<String> choose) {
        int cx = x + w / 2;
        c.centredFit(ArchiveCanvas.tr(K + "sort.question"), cx, y + 2, 1.2f, w - 4, ArchiveCanvas.AMBER);
        c.centredFit("\"" + title + "\"", cx, y + 16, 0.8f, w - 4, ArchiveCanvas.MID);
        ArchivePurpose[] all = ArchivePurpose.values();
        int cols = columns(w, 100, 2);
        int rows = (all.length + 1 + cols - 1) / cols;
        int top = y + 28;
        int bh = Math.min(18, (y + h - top - 3 * (rows - 1)) / rows);
        int bw = (w - GAP) / cols;
        for (int i = 0; i <= all.length; i++) {
            int bx = x + (i % cols) * (bw + GAP);
            int by = top + (i / cols) * (bh + 3);
            boolean skip = i == all.length;
            String label = skip ? ArchiveCanvas.tr(K + "sort.skip") : ArchiveCanvas.tr(K + "purpose." + all[i].id());
            if (!skip && all[i] == ArchivePurpose.OTHER) label += "...";
            String id = skip ? "" : all[i].id();
            boolean hot = c.hovered(bx, by, bw, bh);
            if (hot) c.fill(bx, by, bw, bh, ArchiveCanvas.AMBER);
            else c.box(bx, by, bw, bh, skip ? ArchiveCanvas.DIM : ArchiveCanvas.AMBER);
            float s = Math.min(0.8f, (bh - 3) / 9f);
            c.fitted(label, bx + 3, by + (bh - c.lineHeight(s)) / 2, s, bw - 6,
                hot ? ArchiveCanvas.CRT : skip ? ArchiveCanvas.DIM : ArchiveCanvas.AMBER);
            c.click(bx, by, bw, bh, () -> choose.accept(id));
        }
    }

    // ---- OTHER: the player's own words ---------------------------------------------------------

    static void other(ArchiveCanvas c, int x, int y, int w, int h, String title, String typed, boolean caret,
                      Runnable save, Runnable back) {
        int cx = x + w / 2;
        c.centredFit(ArchiveCanvas.tr(K + "sort.question"), cx, y + 2, 1.2f, w - 4, ArchiveCanvas.AMBER);
        c.centredFit("\"" + title + "\"", cx, y + 16, 0.8f, w - 4, ArchiveCanvas.MID);
        int top = y + Math.max(30, h / 2 - 30);
        c.centredFit(ArchiveCanvas.tr(K + "sort.other_prompt"), cx, top, 0.85f, w - 4, ArchiveCanvas.AMBER);
        int fw = Math.min(w - 8, 220);
        int fx = cx - fw / 2;
        int fy = top + 14;
        int fh = 16;
        c.box(fx, fy, fw, fh, ArchiveCanvas.AMBER);
        // Typed words are the player's own: drawn as typed, never translated or upper-cased.
        String shown = typed + (caret ? "_" : " ");
        c.fitted(shown, fx + 4, fy + (fh - c.lineHeight(0.9f)) / 2, 0.9f, fw - 8, ArchiveCanvas.AMBER);
        String count = typed.length() + "/" + ArchiveNote.MAX;
        c.text(count, fx + fw - c.width(count, 0.6f), fy + fh + 2, 0.6f, ArchiveCanvas.DIM);
        String ok = ArchiveCanvas.tr(K + "sort.save");
        String cancel = "< " + ArchiveCanvas.tr(K + "sort.back");
        int bw = c.width(ok, 0.85f) + c.width(cancel, 0.85f) + 26;
        int bx = cx - bw / 2;
        bx += c.button(cancel, bx, fy + fh + 14, 0.85f, back) + 10;
        if (ArchiveNote.clean(typed).isEmpty()) c.text(ok, bx + 4, fy + fh + 17, 0.85f, ArchiveCanvas.DIM);
        else c.button(ok, bx, fy + fh + 14, 0.85f, save);
    }

    // ---- STATS (Life stats, My stats) ---------------------------------------------------------------

    static void stats(ArchiveCanvas c, int x, int y, int w, int h, List<ArchiveState.Stat> stats) {
        int cols = columns(w, 64, 5);
        int rows = Math.max(1, (stats.size() + cols - 1) / cols);
        int tw = (w - GAP * (cols - 1)) / cols;
        int th = Math.min(34, (h - GAP * (rows - 1)) / rows);
        float big = Math.min(1.6f, (th - 10) / 10f);
        for (int i = 0; i < stats.size(); i++) {
            ArchiveState.Stat s = stats.get(i);
            int tx = x + (i % cols) * (tw + GAP);
            int ty = y + (i / cols) * (th + GAP);
            c.box(tx, ty, tw, th, ArchiveCanvas.AMBER);
            c.fitted(ArchiveFormat.value(s), tx + 3, ty + 3, big, tw - 6, ArchiveCanvas.AMBER);
            c.fitted(ArchiveCanvas.tr(K + "stat." + s.id()), tx + 3, ty + th - 3 - c.lineHeight(0.65f), 0.65f, tw - 6, ArchiveCanvas.MID);
        }
    }

    // ---- LEADERBOARDS ---------------------------------------------------------------------------

    static int boardsPerPage(int w) {
        return columns(w, 110, 3) * 2;
    }

    static void boards(ArchiveCanvas c, int x, int y, int w, int h, List<ArchiveState.Board> boards, int page) {
        if (boards.isEmpty()) {
            c.centredFit(ArchiveCanvas.tr(K + "boards.none"), x + w / 2, y + h / 2 - 4, 1f, w - 4, ArchiveCanvas.MID);
            return;
        }
        int cols = columns(w, 110, 3);
        int rows = 2;
        int bw = (w - GAP * (cols - 1)) / cols;
        int bh = (h - GAP * (rows - 1)) / rows;
        int perPage = cols * rows;
        for (int i = 0; i < perPage; i++) {
            int idx = page * perPage + i;
            if (idx >= boards.size()) break;
            ArchiveState.Board b = boards.get(idx);
            int bx = x + (i % cols) * (bw + GAP);
            int by = y + (i / cols) * (bh + GAP);
            c.box(bx, by, bw, bh, ArchiveCanvas.SHADOW);
            String title = ArchiveCanvas.tr(b.headerKey())
                + (b.scopeKey().isEmpty() ? "" : " " + ArchiveCanvas.tr(b.scopeKey()));
            c.fitted(title, bx + 3, by + 3, 0.75f, bw - 6, ArchiveCanvas.MID);
            int ry = by + 13;
            for (int r = 0; r < b.top().size() && ry + 8 < by + bh - 10; r++) {
                ArchiveState.Row row = b.top().get(r);
                String score = row.score();
                int sw = c.width(score, 0.7f);
                c.fitted((r + 1) + ". " + row.name(), bx + 3, ry, 0.7f, bw - 10 - sw, ArchiveCanvas.AMBER);
                c.text(score, bx + bw - 3 - sw, ry, 0.7f, ArchiveCanvas.AMBER);
                ry += 8;
            }
            String you = b.yourRank() > 0 ? ArchiveCanvas.tr(K + "boards.you", b.yourRank(), b.yourScore())
                : ArchiveCanvas.tr(K + "boards.you_none");
            c.fitted(you, bx + 3, by + bh - 9, 0.65f, bw - 6, ArchiveCanvas.DIM);
        }
    }

    // ---- MY READS -------------------------------------------------------------------------------

    /** Rows of My Reads that fit {@code h}, under the header and above the footer. */
    static int readsPerPage(int h) {
        return Math.max(1, (h - 26) / 22);
    }

    static void reads(ArchiveCanvas c, int x, int y, int w, int h, ArchiveState state, int page,
                      Consumer<String> print) {
        c.fitted(name(ArchiveProgram.MY_READS), x, y + 1, 1.2f, w / 2, ArchiveCanvas.AMBER);
        String points = ArchiveCanvas.tr(K + "reads.points", state.printPoints());
        float ps = c.fitScale(points, 0.7f, w / 2);
        c.text(points, x + w - c.width(points, ps), y + 3, ps, ArchiveCanvas.MID);
        List<ArchiveState.Read> reads = state.reads();
        if (reads.isEmpty()) {
            c.wrapped(ArchiveCanvas.tr(K + "reads.empty"), x + 4, y + h / 2 - 8, 0.85f, w - 8, 3, ArchiveCanvas.MID);
            c.fitted(requestLine(state.request()), x, y + h - 8, 0.6f, w, ArchiveCanvas.MID);
            return;
        }
        int per = readsPerPage(h);
        int pages = (reads.size() + per - 1) / per;
        int p = Math.floorMod(page, pages);
        int top = y + 16;
        for (int i = 0; i < per; i++) {
            int idx = p * per + i;
            if (idx >= reads.size()) break;
            readRow(c, x, top + i * 22, w, 20, reads.get(idx), state.printPoints(), print);
        }
        int left = w;
        if (pages > 1) {
            String pageText = ArchiveCanvas.tr(K + "reads.page", p + 1, pages);
            int pw = c.width(pageText, 0.6f);
            c.text(pageText, x + w - pw, y + h - 8, 0.6f, ArchiveCanvas.DIM);
            left = w - pw - 8;
        }
        c.fitted(requestLine(state.request()), x, y + h - 8, 0.6f, left, ArchiveCanvas.MID);
    }

    /** "Bring 28 Paper for a print": what the bots want next, less what is already handed in. */
    static String requestLine(games.brennan.dungeontrain.archivebot.archive.ArchivePrintRequest request) {
        if (!request.valid()) return "";
        net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.tryParse(request.item());
        if (id == null) return "";
        String item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id).getDescription().getString();
        return ArchiveCanvas.tr(K + "reads.request", request.remaining(), item);
    }

    /** A 5x3 pixel up-arrow (the vote mark), its left edge at {@code x}. */
    private static void upArrow(ArchiveCanvas c, int x, int y) {
        c.fill(x + 2, y, 1, 1, ArchiveCanvas.AMBER);
        c.fill(x + 1, y + 1, 3, 1, ArchiveCanvas.AMBER);
        c.fill(x, y + 2, 5, 1, ArchiveCanvas.AMBER);
    }

    private static void readRow(ArchiveCanvas c, int x, int y, int w, int rh, ArchiveState.Read r, int points,
                                Consumer<String> print) {
        c.box(x, y, w, rh, ArchiveCanvas.FAINT);
        int right = x + w - 3;
        if (r.printable()) {
            String label = ArchiveCanvas.tr(K + "reads.print");
            int bw = c.width(label, 0.7f) + 8;
            right -= bw;
            if (points > 0) {
                boolean hot = c.hovered(right, y + 3, bw, rh - 6);
                if (hot) c.fill(right, y + 3, bw, rh - 6, ArchiveCanvas.AMBER);
                else c.box(right, y + 3, bw, rh - 6, ArchiveCanvas.AMBER);
                c.text(label, right + 4, y + 6, 0.7f, hot ? ArchiveCanvas.CRT : ArchiveCanvas.AMBER);
                c.click(right, y + 3, bw, rh - 6, () -> print.accept(r.key()));
            } else {
                c.box(right, y + 3, bw, rh - 6, ArchiveCanvas.SHADOW);
                c.text(label, right + 4, y + 6, 0.7f, ArchiveCanvas.SHADOW);
            }
            right -= 6;
        }
        if (r.up() >= 0) {
            String votes = Integer.toString(r.up());
            right -= c.width(votes, 0.7f);
            c.text(votes, right, y + 6, 0.7f, ArchiveCanvas.AMBER);
            right -= 7;
            upArrow(c, right, y + 7);
            right -= 6;
        }
        // Titles and authors are the books' own words: drawn as written, never upper-cased.
        String title = r.title().isEmpty() ? ArchiveCanvas.tr(K + "reads.untitled") : r.title();
        c.fitted(title, x + 3, y + 2, 0.8f, right - x - 4, ArchiveCanvas.AMBER);
        if (!r.author().isEmpty()) {
            c.fitted(net.minecraft.network.chat.Component.translatable(K + "reads.by", r.author()).getString(),
                x + 3, y + 11, 0.6f, right - x - 4, ArchiveCanvas.MID);
        }
    }

    // ---- COMING SOON ----------------------------------------------------------------------------

    static void comingSoon(ArchiveCanvas c, int x, int y, int w, int h, ArchiveProgram p) {
        int cx = x + w / 2;
        c.centredFit(name(p), cx, y + h / 2 - 28, 2f, w - 4, ArchiveCanvas.AMBER);
        c.centredFit(ArchiveCanvas.tr(K + "coming_soon"), cx, y + h / 2 - 6, 0.9f, w - 4, ArchiveCanvas.MID);
        c.wrapped(desc(p), x + w / 10, y + h / 2 + 8, 0.8f, w * 4 / 5, 3, ArchiveCanvas.DIM);
    }
}
