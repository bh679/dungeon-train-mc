package games.brennan.dungeontrain.narrative.reply;

import games.brennan.dungeontrain.narrative.BookFactory;

/**
 * The title a reply signs under: {@code Re:"<original>"} for a player's first reply to a book, then
 * {@code Re:"<original>" 2}, {@code Re:"<original>" 3}… for each later one. A reply to a reply always
 * names the ROOT book, so a chain never reads {@code Re:"Re:..."}.
 *
 * <p>Fits vanilla's 32-character written-book title cap ({@link BookFactory#MAX_TITLE_CHARS}) by cutting
 * the original title inside the quotes and marking the cut with {@code …}; the number is never cut.
 * The relay assigns the same title authoritatively on upload; this is what the signed copy and the
 * no-relay fallback carry.</p>
 */
public final class ReplyTitle {

    static final String PREFIX = "Re:\"";
    static final String SUFFIX = "\"";
    static final String ELLIPSIS = "…";

    private ReplyTitle() {}

    /**
     * @param rootTitle the original book's title (blank allowed)
     * @param number    1 for the first reply, 2 for the second, …; values below 1 read as 1
     */
    public static String format(String rootTitle, int number) {
        String root = rootTitle == null ? "" : rootTitle.strip();
        String num = number > 1 ? " " + number : "";
        int budget = BookFactory.MAX_TITLE_CHARS - PREFIX.length() - SUFFIX.length() - num.length();
        return PREFIX + fit(root, budget) + SUFFIX + num;
    }

    /** {@code text} cut to at most {@code budget} chars, never splitting a surrogate pair. */
    static String fit(String text, int budget) {
        if (budget <= 0) return "";
        if (text.length() <= budget) return text;
        int keep = budget - ELLIPSIS.length();
        if (keep <= 0) return ELLIPSIS.substring(0, Math.min(budget, ELLIPSIS.length()));
        if (Character.isHighSurrogate(text.charAt(keep - 1))) keep--;
        return text.substring(0, keep).stripTrailing() + ELLIPSIS;
    }
}
