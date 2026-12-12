package games.brennan.dungeontrain.archivebot.archive;

/**
 * One book a player has read, as My Reads lists it.
 *
 * @param key       stable book key ({@link ArchiveBookKey}), one row per key
 * @param bookType  vote vocabulary type ("random", "narrative", "shared", "starting") or "" when votes don't apply
 * @param bookId    vote vocabulary id, or ""
 * @param title     title as read ("" until the relay supplies it, for backfilled community books)
 * @param author    author as read, or ""
 * @param rebuild   how to print it again, or {@link Rebuild#NONE}
 * @param firstRead epoch millis of the first read
 */
public record ArchiveRead(String key, String bookType, String bookId, String title, String author,
                          Rebuild rebuild, long firstRead) {

    /** Longest title or author kept. */
    public static final int MAX_TEXT = 64;

    public ArchiveRead {
        bookType = nz(bookType);
        bookId = nz(bookId);
        title = clip(title);
        author = clip(author);
        rebuild = rebuild == null ? Rebuild.NONE : rebuild;
    }

    public boolean printable() {
        return rebuild.kind() != Rebuild.Kind.NONE;
    }

    public ArchiveRead withText(String newTitle, String newAuthor) {
        return new ArchiveRead(key, bookType, bookId, newTitle, newAuthor, rebuild, firstRead);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String clip(String s) {
        String t = nz(s).trim();
        return t.length() > MAX_TEXT ? t.substring(0, MAX_TEXT) : t;
    }

    /**
     * Enough to build the same book again: a random book or welcome book by basename and variant, or a
     * story letter by story basename, letter index (1-based) and variant.
     */
    public record Rebuild(Kind kind, String name, int index, int variant) {
        public enum Kind { NONE, RANDOM, LETTER, STARTING }

        public static final Rebuild NONE = new Rebuild(Kind.NONE, "", 0, 0);

        public Rebuild {
            kind = kind == null ? Kind.NONE : kind;
            name = name == null ? "" : name;
        }
    }
}
