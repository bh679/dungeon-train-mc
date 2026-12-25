package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveState;
import games.brennan.dungeontrain.archivebot.archive.WorldFirsts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The world firsts boards inside LEADERBOARDS ({@link WorldFirsts}): how their rows read in a grid box
 * and in the opened list, and the box above the list that counts what is still unclaimed.
 */
final class ArchiveFirstsViews {

    private static final String K = "gui.dungeontrain.archive.firsts.";

    /** Height of the counting box above an opened list, with the gap under it. */
    static final int TOP_BOX = 15;
    /** Height of the column names over the number 1 items. */
    static final int COLUMN_HEAD = 9;

    private ArchiveFirstsViews() {}

    static boolean is(ArchiveState.Board b) {
        return WorldFirsts.isFirstsBoard(b.id());
    }

    /** Room an opened board needs between its title and its first row. */
    static int listHead(ArchiveState.Board b) {
        if (!is(b)) return 0;
        return TOP_BOX + (WorldFirsts.ITEMS.equals(b.id()) ? COLUMN_HEAD : 0);
    }

    // ---- words ----------------------------------------------------------------------------------

    /** The line under a grid box's rows. */
    static String foot(ArchiveState.Board b) {
        return WorldFirsts.ITEMS.equals(b.id()) ? ArchiveCanvas.tr(K + "items_found.short", b.count())
            : ArchiveCanvas.tr(K + "unclaimed.short", b.count());
    }

    /** The line beside Back on an opened board, or "" for the ranking, which keeps the usual "You: #3". */
    static String you(ArchiveState.Board b) {
        return ArchiveCanvas.tr(K + "you_hold", b.yourRank());
    }

    /** A title or item name sent as a translation key reads in this player's language; anything else as sent. */
    static String label(String keyOrText) {
        return I18n.exists(keyOrText) ? ArchiveCanvas.tr(keyOrText) : keyOrText;
    }

    /** The left of an advancement or item row: "???" for a masked advancement. */
    static String name(ArchiveState.Board b, ArchiveState.Row row) {
        if (WorldFirsts.ITEMS.equals(b.id())) return ArchiveCanvas.tr(K + "number_one", label(row.name()));
        return row.name().isEmpty() ? ArchiveCanvas.tr(K + "hidden") : label(row.name());
    }

    /** Whether an advancement row has no first yet. */
    static boolean unclaimed(ArchiveState.Board b, ArchiveState.Row row) {
        return WorldFirsts.ADVANCEMENTS.equals(b.id()) && row.extra().isEmpty();
    }

    /** "12 SEP 2026" in the player's language, or "" when {@code millis} is not a time. */
    static String date(String millis) {
        try {
            long ms = Long.parseLong(millis);
            if (ms <= 0L) return "";
            String lang = Minecraft.getInstance().getLanguageManager().getSelected();
            Locale locale = Locale.forLanguageTag(lang.replace('_', '-'));
            return DateTimeFormatter.ofPattern("d MMM yyyy", locale)
                .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())).toUpperCase(locale);
        } catch (RuntimeException e) {
            return "";
        }
    }

    // ---- rows -----------------------------------------------------------------------------------

    /** A row in a grid box: the name on the left, the earner or finder on the right. */
    static void tileRow(ArchiveCanvas c, int x, int y, int w, int rh, float scale, ArchiveState.Board b, ArchiveState.Row row) {
        boolean none = unclaimed(b, row);
        int colour = paint(c, x, y, w, rh, row, none);
        String right = none ? ArchiveCanvas.tr(K + "nobody") : row.score();
        int rw = c.width(right, scale);
        c.fitted(clipped(c, name(b, row), scale, w - 6 - rw), x + 1, y, scale, w - 6 - rw, colour);
        c.text(right, x + w - 1 - rw, y, scale, colour);
    }

    private static final int RIGHT_SHARE = 58;
    private static final String CUT_MARK = "..";

    /** A row of an opened board. */
    static void listRow(ArchiveCanvas c, int x, int y, int w, int rh, float scale, ArchiveState.Board b, ArchiveState.Row row) {
        if (WorldFirsts.ITEMS.equals(b.id())) {
            int colour = paint(c, x, y, w, rh, row, false);
            columns(c, x, y, w, scale, colour, name(b, row), row.score(), row.extra());
            return;
        }
        boolean none = unclaimed(b, row);
        int colour = paint(c, x, y, w, rh, row, none);
        String when = date(row.extra());
        String right = none ? ArchiveCanvas.tr(K + "nobody")
            : when.isEmpty() ? row.score() : row.score().isEmpty() ? when : row.score() + "  " + when;
        // The right side never takes more than 58% of the row, so a long title keeps room to be read.
        float rs = c.fitScale(right, scale, w * RIGHT_SHARE / 100);
        int rw = c.width(right, rs);
        String left = clipped(c, name(b, row), scale, w - 6 - rw);
        c.fitted(left, x + 1, y, scale, w - 6 - rw, colour);
        c.text(right, x + w - 1 - rw, y, rs, colour);
    }

    /** {@code s} as it fits {@code maxW} at the smallest scale: cut short with two dots when it cannot. */
    static String clipped(ArchiveCanvas c, String s, float scale, int maxW) {
        float smallest = c.fitScale(s, scale, maxW);
        if (c.width(s, smallest) <= maxW) return s;
        String cut = s;
        while (cut.length() > 1 && c.width(cut + CUT_MARK, smallest) > maxW) cut = cut.substring(0, cut.length() - 1);
        return cut.stripTrailing() + CUT_MARK;
    }

    /** Amber behind the reader's own row; returns the text colour for it. */
    private static int paint(ArchiveCanvas c, int x, int y, int w, int rh, ArchiveState.Row row, boolean dim) {
        if (row.you()) c.fill(x, y - 1, w, rh, ArchiveCanvas.AMBER);
        return row.you() ? ArchiveCanvas.CRT : dim ? ArchiveCanvas.DIM : ArchiveCanvas.AMBER;
    }

    /** Item, finder, holder: the item takes the widest column, the holder is set against the right edge. */
    private static void columns(ArchiveCanvas c, int x, int y, int w, float scale, int colour,
                                String item, String found, String held) {
        int itemW = w * 2 / 5;
        int nameW = (w - itemW) / 2;
        c.fitted(item, x + 1, y, scale, itemW - 4, colour);
        c.fitted(found, x + itemW, y, scale, nameW - 4, colour);
        float s = c.fitScale(held, scale, nameW - 2);
        c.text(held, x + w - 1 - c.width(held, s), y, s, colour);
    }

    // ---- the top of an opened board ---------------------------------------------------------------

    /** The counting box, and under it the column names of the items board. */
    static void head(ArchiveCanvas c, int x, int y, int w, ArchiveState.Board b) {
        boolean items = WorldFirsts.ITEMS.equals(b.id());
        c.box(x, y, w, TOP_BOX - 3, ArchiveCanvas.SHADOW);
        String left = ArchiveCanvas.tr(K + (items ? "items_found" : "unclaimed"));
        String right = items ? Integer.toString(b.count()) : ArchiveCanvas.tr(K + "of", b.count(), b.total());
        int rw = c.width(right, 0.75f);
        c.fitted(left, x + 4, y + 3, 0.75f, w - 12 - rw, ArchiveCanvas.MID);
        c.text(right, x + w - 4 - rw, y + 3, 0.75f, ArchiveCanvas.AMBER);
        if (items) {
            columns(c, x, y + TOP_BOX, w, 0.7f, ArchiveCanvas.DIM, ArchiveCanvas.tr(K + "item"),
                ArchiveCanvas.tr(K + "found_by"), ArchiveCanvas.tr(K + "held_by"));
        }
    }
}
