package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveState;
import games.brennan.dungeontrain.archivebot.archive.WorldFirsts;
import games.brennan.dungeontrain.loot.VaultFindFate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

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
        return TOP_BOX + (WorldFirsts.ITEMS.equals(b.id()) || isItem(b) ? COLUMN_HEAD : 0);
    }

    /** The list of every find of one item. */
    static boolean isItem(ArchiveState.Board b) {
        return WorldFirsts.isItemBoard(b.id());
    }

    /** A rare item nobody has found: its row carries no name. */
    static boolean unfound(ArchiveState.Board b, ArchiveState.Row row) {
        return WorldFirsts.ITEMS.equals(b.id()) && row.name().isEmpty();
    }

    /** The board a found item's row opens: empty until the server answers with its rows. */
    static ArchiveState.Board itemBoard(ArchiveState.Row row) {
        return new ArchiveState.Board(WorldFirsts.ITEM_PREFIX + row.name(), row.name(), K + "item_list", List.of(),
            0, "", 0, 0);
    }

    /** The heading of an item's list: "Every Mace found". */
    static String itemTitle(ArchiveState.Board b) {
        return ArchiveCanvas.tr(b.scopeKey(), label(b.headerKey()));
    }

    /** A vault kind as the relay names it, in this player's language; an unknown one as sent. */
    static String vault(String wire) {
        String key = K + "vault." + wire;
        return I18n.exists(key) ? ArchiveCanvas.tr(key) : wire;
    }

    // ---- words ----------------------------------------------------------------------------------

    /** The line under a grid box's rows. */
    static String foot(ArchiveState.Board b) {
        return WorldFirsts.ITEMS.equals(b.id()) ? ArchiveCanvas.tr(K + "items_found.short", b.count())
            : ArchiveCanvas.tr(K + "unclaimed.short", b.count());
    }

    /** The line beside Back on an opened board, or "" for the ranking, which keeps the usual "You: #3". */
    static String you(ArchiveState.Board b) {
        if (isItem(b)) return "";
        return ArchiveCanvas.tr(K + "you_hold", b.yourRank());
    }

    /** A title or item name sent as a translation key reads in this player's language; anything else as sent. */
    static String label(String keyOrText) {
        return I18n.exists(keyOrText) ? ArchiveCanvas.tr(keyOrText) : keyOrText;
    }

    /** The left of an advancement or item row: "???" for a masked advancement. */
    static String name(ArchiveState.Board b, ArchiveState.Row row) {
        if (unfound(b, row)) return ArchiveCanvas.tr(K + "hidden_item");
        if (WorldFirsts.ITEMS.equals(b.id())) return ArchiveCanvas.tr(K + "number_one", label(row.name()));
        return row.name().isEmpty() ? ArchiveCanvas.tr(K + "hidden") : label(row.name());
    }

    /** Who holds a number 1 item, or once it is destroyed how it went: "Burned by Ada". */
    static String held(ArchiveState.Row row) {
        String fate = VaultFindFate.wireOf(row.place());
        return fate.isEmpty() ? row.extra() : ArchiveCanvas.tr(K + "fate." + fate, row.extra());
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
        boolean lost = unfound(b, row);
        int colour = paint(c, x, y, w, rh, row, none || lost);
        String right = lost ? NONE : none ? ArchiveCanvas.tr(K + "nobody") : row.score();
        int rw = c.width(right, scale);
        c.fitted(clipped(c, name(b, row), scale, w - 6 - rw), x + 1, y, scale, w - 6 - rw, colour);
        c.text(right, x + w - 1 - rw, y, scale, colour);
    }

    private static final int RIGHT_SHARE = 58;
    private static final String CUT_MARK = "..";
    /** Most of a row, in percent, that a finder's name keeps when the holder's side needs the room. */
    private static final int FOUND_SHARE = 18;
    private static final int COLUMN_GAP = 4;
    /** Stands in a column of a rare item nobody has found. */
    private static final String NONE = "-";

    /** A row of an opened board. */
    static void listRow(ArchiveCanvas c, int x, int y, int w, int rh, float scale, ArchiveState.Board b,
                        ArchiveState.Row row, Consumer<ArchiveState.Board> open) {
        if (isItem(b)) {
            int colour = paint(c, x, y, w, rh, row, false);
            finds(c, x, y, w, scale, colour, "#" + row.place(), row.name(), vault(row.score()), date(row.extra()));
            return;
        }
        if (unfound(b, row)) {
            columns(c, x, y, w, scale, ArchiveCanvas.DIM, name(b, row), NONE, ArchiveCanvas.DIM, NONE);
            return;
        }
        if (WorldFirsts.ITEMS.equals(b.id())) {
            // A found item opens the list of every one of it found.
            if (!row.you() && c.hovered(x, y - 1, w, rh)) c.fill(x, y - 1, w, rh, ArchiveCanvas.SHADOW);
            int colour = paint(c, x, y, w, rh, row, false);
            c.click(x, y - 1, w, rh, () -> open.accept(itemBoard(row)));
            columns(c, x, y, w, scale, colour, name(b, row), row.score(), row.place() == VaultFindFate.NONE ? colour : ArchiveCanvas.DIM, held(row));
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

    /**
     * Item, finder, holder: the item takes the widest column, the holder is set against the right edge.
     * How an item was destroyed needs more room than a name, so the finder's column gives way to it;
     * what still does not fit is cut short.
     */
    private static void columns(ArchiveCanvas c, int x, int y, int w, float scale, int colour,
                                String item, String found, int heldColour, String held) {
        int itemW = w * 2 / 5;
        int room = w - itemW;
        int foundLeast = Math.min(leastWidth(c, found, scale), w * FOUND_SHARE / 100) + COLUMN_GAP;
        int foundW = Math.max(foundLeast, Math.min(room / 2, room - c.width(held, scale) - COLUMN_GAP));
        c.fitted(clipped(c, item, scale, itemW - 4), x + 1, y, scale, itemW - 4, colour);
        c.fitted(clipped(c, found, scale, foundW - COLUMN_GAP), x + itemW, y, scale, foundW - COLUMN_GAP, colour);
        String right = clipped(c, held, scale, room - foundW - 2);
        float s = c.fitScale(right, scale, room - foundW - 2);
        c.text(right, x + w - 1 - c.width(right, s), y, s, heldColour);
    }

    /** The least room {@code s} can be drawn in without being cut. */
    private static int leastWidth(ArchiveCanvas c, String s, float scale) {
        return c.width(s, c.fitScale(s, scale, 1));
    }

    /** Number, finder, vault kind, date: the date is set against the right edge. */
    private static void finds(ArchiveCanvas c, int x, int y, int w, float scale, int colour,
                              String number, String found, String vault, String when) {
        int numW = w * 14 / 100;
        int nameW = w * 34 / 100;
        int vaultW = w * 22 / 100;
        c.fitted(number, x + 1, y, scale, numW - 3, colour);
        c.fitted(clipped(c, found, scale, nameW - 4), x + numW, y, scale, nameW - 4, colour);
        c.fitted(vault, x + numW + nameW, y, scale, vaultW - 4, colour);
        float s = c.fitScale(when, scale, w - numW - nameW - vaultW - 2);
        c.text(when, x + w - 1 - c.width(when, s), y, s, colour);
    }

    // ---- the top of an opened board ---------------------------------------------------------------

    /** The counting box, and under it the column names of the items board. */
    static void head(ArchiveCanvas c, int x, int y, int w, ArchiveState.Board b) {
        boolean items = WorldFirsts.ITEMS.equals(b.id());
        c.box(x, y, w, TOP_BOX - 3, ArchiveCanvas.SHADOW);
        boolean item = isItem(b);
        String left = ArchiveCanvas.tr(K + (item ? "found_so_far" : items ? "items_found" : "unclaimed"));
        String right = item ? Integer.toString(b.count()) : ArchiveCanvas.tr(K + "of", b.count(), b.total());
        int rw = c.width(right, 0.75f);
        c.fitted(left, x + 4, y + 3, 0.75f, w - 12 - rw, ArchiveCanvas.MID);
        c.text(right, x + w - 4 - rw, y + 3, 0.75f, ArchiveCanvas.AMBER);
        if (item) {
            finds(c, x, y + TOP_BOX, w, 0.7f, ArchiveCanvas.DIM, ArchiveCanvas.tr(K + "number"),
                ArchiveCanvas.tr(K + "found_by"), ArchiveCanvas.tr(K + "vault"), ArchiveCanvas.tr(K + "date"));
        }
        if (items) {
            columns(c, x, y + TOP_BOX, w, 0.7f, ArchiveCanvas.DIM, ArchiveCanvas.tr(K + "item"),
                ArchiveCanvas.tr(K + "found_by"), ArchiveCanvas.DIM, ArchiveCanvas.tr(K + "held_by"));
        }
    }
}
