package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveLadder;
import games.brennan.dungeontrain.archivebot.archive.ArchiveProgram;
import games.brennan.dungeontrain.archivebot.archive.ArchivePurpose;
import games.brennan.dungeontrain.archivebot.archive.ArchiveState;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** The archive screen's pages, each drawn into the glass below the menu bar. */
final class ArchiveViews {

    private static final String K = "gui.dungeontrain.archive.";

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

    // ---- HOME: every program as a card ---------------------------------------------------------

    static void home(ArchiveCanvas c, int x, int y, int w, int h, Set<ArchiveProgram> unlocked,
                     Consumer<ArchiveProgram> pick) {
        int cols = 4;
        int gap = 6;
        int cw = (w - gap * (cols - 1)) / cols;
        int ch = (h - gap) / 2;
        ArchiveProgram[] all = ArchiveProgram.values();
        for (int i = 0; i < all.length; i++) {
            ArchiveProgram p = all[i];
            int cx = x + (i % cols) * (cw + gap);
            int cy = y + (i / cols) * (ch + gap);
            card(c, cx, cy, cw, ch, p, ArchiveLadder.state(p, unlocked), () -> pick.accept(p));
        }
    }

    private static void card(ArchiveCanvas c, int x, int y, int w, int h, ArchiveProgram p,
                             ArchiveLadder.State state, Runnable onClick) {
        boolean hot = c.hovered(x, y, w, h);
        int colour = switch (state) {
            case OPEN -> ArchiveCanvas.AMBER;
            case READY -> ArchiveCanvas.MID;
            case LOCKED -> ArchiveCanvas.DIM;
        };
        if (hot) c.fill(x, y, w, h, state == ArchiveLadder.State.OPEN ? 0x33FFB000 : 0x22A07212);
        switch (state) {
            case OPEN -> c.box(x, y, w, h, colour);
            case READY -> c.dashedBox(x, y, w, h, colour);
            case LOCKED -> c.box(x, y, w, h, ArchiveCanvas.FAINT);
        }
        int pad = 5;
        c.fitted(name(p), x + pad, y + pad, 1f, w - pad * 2, colour);
        c.wrapped(desc(p), x + pad, y + pad + 13, 0.75f, w - pad * 2, 4, colour);
        String status = switch (state) {
            case OPEN -> ArchiveCanvas.tr(K + "open");
            case READY -> ArchiveCanvas.tr(K + "ready");
            case LOCKED -> ArchiveCanvas.tr(K + "locked");
        };
        c.fitted(status, x + pad, y + h - pad - 7, 0.75f, w - pad * 2,
            state == ArchiveLadder.State.OPEN ? ArchiveCanvas.AMBER : ArchiveCanvas.DIM);
        c.click(x, y, w, h, onClick);
    }

    // ---- ACCESS DENIED --------------------------------------------------------------------------

    static void denied(ArchiveCanvas c, int x, int y, int w, int h, ArchiveProgram p,
                       Set<ArchiveProgram> unlocked, Consumer<ArchiveProgram> pick, Runnable home) {
        int cx = x + w / 2;
        int top = y + h / 2 - 46;
        c.centred("C:\\ARCHIVE\\" + name(p).replace(' ', '_'), cx, top, 0.75f, ArchiveCanvas.MID);
        c.centred(ArchiveCanvas.tr(K + "access_denied"), cx, top + 12, 2f, ArchiveCanvas.AMBER);
        c.centred(ArchiveCanvas.tr(K + "locked_here"), cx, top + 34, 1f, ArchiveCanvas.AMBER);

        List<ArchiveProgram> missing = ArchiveLadder.missing(p, unlocked);
        int ly = top + 52;
        String lead = ArchiveCanvas.tr(K + "to_unlock") + " ";
        if (missing.isEmpty()) {
            String line = lead + how(p);
            int lw = Math.min(w - 20, c.width(line, 1f) + 10);
            c.box(cx - lw / 2, ly - 3, lw, 14, ArchiveCanvas.AMBER);
            c.fitted(line, cx - lw / 2 + 5, ly, 1f, lw - 10, ArchiveCanvas.AMBER);
        } else {
            String unlock = lead + ArchiveCanvas.tr(K + "unlock") + " ";
            String and = " " + ArchiveCanvas.tr(K + "and") + " ";
            int total = c.width(unlock, 1f);
            for (int i = 0; i < missing.size(); i++) {
                total += c.width(name(missing.get(i)) + " >", 1f) + (i > 0 ? c.width(and, 1f) : 0);
            }
            int lx = cx - total / 2;
            c.box(lx - 5, ly - 3, total + 10, 14, ArchiveCanvas.AMBER);
            c.text(unlock, lx, ly, 1f, ArchiveCanvas.AMBER);
            lx += c.width(unlock, 1f);
            for (int i = 0; i < missing.size(); i++) {
                if (i > 0) {
                    c.text(and, lx, ly, 1f, ArchiveCanvas.AMBER);
                    lx += c.width(and, 1f);
                }
                ArchiveProgram target = missing.get(i);
                String link = name(target) + " >";
                int lw = c.width(link, 1f);
                boolean hot = c.hovered(lx, ly - 1, lw, 10);
                c.text(link, lx, ly, 1f, hot ? 0xFFFFE08A : ArchiveCanvas.AMBER);
                c.fill(lx, ly + 9, lw, 1, ArchiveCanvas.AMBER);
                c.click(lx, ly - 1, lw, 11, () -> pick.accept(target));
                lx += lw;
            }
        }
        String back = "< " + ArchiveCanvas.tr(K + "home");
        c.button(back, cx - (c.width(back, 1f) + 8) / 2, ly + 22, 1f, home);
    }

    // ---- NEW PROGRAM UNLOCKED -------------------------------------------------------------------

    static void unlocked(ArchiveCanvas c, int x, int y, int w, int h, ArchiveProgram p, Runnable open, Runnable next) {
        int cx = x + w / 2;
        int top = y + h / 2 - 50;
        c.centred(ArchiveCanvas.tr(K + "unlocked"), cx, top, 1f, ArchiveCanvas.MID);
        c.centred(name(p), cx, top + 14, 2.5f, ArchiveCanvas.AMBER);
        c.wrapped(desc(p), x + w / 6, top + 44, 1f, w * 2 / 3, 3, ArchiveCanvas.AMBER);
        String run = ArchiveCanvas.tr(K + "open");
        String later = ArchiveCanvas.tr(K + "continue");
        int bw = c.width(run, 1f) + c.width(later, 1f) + 26;
        int bx = cx - bw / 2;
        bx += c.button(run, bx, top + 80, 1f, open) + 10;
        c.button(later, bx, top + 80, 1f, next);
    }

    // ---- WHAT IS THIS BOOK FOR? -----------------------------------------------------------------

    static void sort(ArchiveCanvas c, int x, int y, int w, int h, String title, Consumer<String> choose) {
        int cx = x + w / 2;
        c.centred(ArchiveCanvas.tr(K + "sort.question"), cx, y + 4, 1.5f, ArchiveCanvas.AMBER);
        c.centred("\"" + title + "\"", cx, y + 20, 1f, ArchiveCanvas.MID);
        ArchivePurpose[] all = ArchivePurpose.values();
        int cols = 2;
        int gap = 5;
        int bw = (w - 40 - gap) / cols;
        int bh = 15;
        int top = y + 36;
        for (int i = 0; i <= all.length; i++) {
            int bx = x + 20 + (i % cols) * (bw + gap);
            int by = top + (i / cols) * (bh + gap);
            boolean skip = i == all.length;
            String label = skip ? ArchiveCanvas.tr(K + "sort.skip") : ArchiveCanvas.tr(K + "purpose." + all[i].id());
            String id = skip ? "" : all[i].id();
            boolean hot = c.hovered(bx, by, bw, bh);
            if (hot) c.fill(bx, by, bw, bh, ArchiveCanvas.AMBER);
            else c.box(bx, by, bw, bh, skip ? ArchiveCanvas.DIM : ArchiveCanvas.AMBER);
            c.fitted(label, bx + 5, by + 4, 1f, bw - 10, hot ? ArchiveCanvas.CRT : skip ? ArchiveCanvas.DIM : ArchiveCanvas.AMBER);
            c.click(bx, by, bw, bh, () -> choose.accept(id));
        }
    }

    // ---- STATS (Life stats, My stats) ---------------------------------------------------------------

    static void stats(ArchiveCanvas c, int x, int y, int w, int h, List<ArchiveState.Stat> stats) {
        int cols = 5;
        int gap = 6;
        int tw = (w - gap * (cols - 1)) / cols;
        int th = 34;
        for (int i = 0; i < stats.size(); i++) {
            ArchiveState.Stat s = stats.get(i);
            int tx = x + (i % cols) * (tw + gap);
            int ty = y + (i / cols) * (th + gap);
            c.box(tx, ty, tw, th, ArchiveCanvas.AMBER);
            c.fitted(ArchiveFormat.value(s), tx + 5, ty + 5, 1.75f, tw - 10, ArchiveCanvas.AMBER);
            c.fitted(ArchiveCanvas.tr(K + "stat." + s.id()), tx + 5, ty + th - 11, 0.75f, tw - 10, ArchiveCanvas.MID);
        }
    }

    // ---- LEADERBOARDS ---------------------------------------------------------------------------

    static void boards(ArchiveCanvas c, int x, int y, int w, int h, List<ArchiveState.Board> boards, int page) {
        if (boards.isEmpty()) {
            c.centred(ArchiveCanvas.tr(K + "boards.none"), x + w / 2, y + h / 2 - 4, 1f, ArchiveCanvas.MID);
            return;
        }
        int cols = 3;
        int rows = 2;
        int gap = 6;
        int bw = (w - gap * (cols - 1)) / cols;
        int bh = (h - 14 - gap * (rows - 1)) / rows;
        int perPage = cols * rows;
        for (int i = 0; i < perPage; i++) {
            int idx = page * perPage + i;
            if (idx >= boards.size()) break;
            ArchiveState.Board b = boards.get(idx);
            int bx = x + (i % cols) * (bw + gap);
            int by = y + (i / cols) * (bh + gap);
            c.box(bx, by, bw, bh, ArchiveCanvas.SHADOW);
            String title = ArchiveCanvas.tr(b.headerKey())
                + (b.scopeKey().isEmpty() ? "" : " " + ArchiveCanvas.tr(b.scopeKey()));
            c.fitted(title, bx + 4, by + 4, 0.85f, bw - 8, ArchiveCanvas.MID);
            int ry = by + 16;
            for (int r = 0; r < b.top().size(); r++) {
                ArchiveState.Row row = b.top().get(r);
                String score = row.score();
                int sw = c.width(score, 0.85f);
                c.fitted((r + 1) + ". " + row.name(), bx + 4, ry, 0.85f, bw - 14 - sw, ArchiveCanvas.AMBER);
                c.text(score, bx + bw - 4 - sw, ry, 0.85f, ArchiveCanvas.AMBER);
                ry += 10;
            }
            String you = b.yourRank() > 0 ? ArchiveCanvas.tr(K + "boards.you", b.yourRank(), b.yourScore())
                : ArchiveCanvas.tr(K + "boards.you_none");
            c.fitted(you, bx + 4, by + bh - 11, 0.75f, bw - 8, ArchiveCanvas.DIM);
        }
    }

    // ---- COMING SOON ----------------------------------------------------------------------------

    static void comingSoon(ArchiveCanvas c, int x, int y, int w, int h, ArchiveProgram p) {
        int cx = x + w / 2;
        c.centred(name(p), cx, y + h / 2 - 30, 2f, ArchiveCanvas.AMBER);
        c.centred(ArchiveCanvas.tr(K + "coming_soon"), cx, y + h / 2 - 4, 1f, ArchiveCanvas.MID);
        c.wrapped(desc(p), x + w / 6, y + h / 2 + 12, 1f, w * 2 / 3, 3, ArchiveCanvas.DIM);
    }
}
