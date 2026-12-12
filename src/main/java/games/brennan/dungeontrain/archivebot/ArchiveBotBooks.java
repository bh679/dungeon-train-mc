package games.brennan.dungeontrain.archivebot;

/**
 * What an Archive Bot does with the item a player right-clicks it with. Pure, so the rules can be
 * tested without a server: the caller reads the stack and the player into {@link Held}.
 *
 * <p>Only signed books are ever uploaded, and only a player's own: a book they wrote and kept
 * (signed while sharing was off), credited to them, not a prop written in the editor, not already
 * filed by a bot. Every other written book is accepted and kept. A Book and Quill is refused.</p>
 */
public final class ArchiveBotBooks {

    private ArchiveBotBooks() {}

    /** The outcome of a right-click. */
    public enum Decision {
        /** Not a book at all: the click opens the archive. */
        OPEN_ARCHIVE,
        /** A Book and Quill: unsigned, refused, the player keeps it. */
        REFUSE_UNSIGNED,
        /** The player's own book, but they can't share right now (no consent, uploads paused): refused. */
        REFUSE_CANNOT_SHARE,
        /** The player's own book: uploaded to the archive, then kept by the bot. */
        UPLOAD_AND_KEEP,
        /** Anyone else's book (or a book that doesn't upload): kept by the bot, no upload. */
        KEEP
    }

    /**
     * What the player is holding, as far as the rules care.
     *
     * @param writable      a Book and Quill
     * @param written       a signed (written) book
     * @param playerWritten carries the "written by a player and kept" marker
     * @param ownAuthor     its author is the clicking player
     * @param editorProp    written in the editor as a prop
     * @param archived      already filed by a bot
     * @param uploadExempt  a book that never uploads: a Death or Love Note, a copy, or a reply
     * @param canShare      the player may contribute right now (consent given, uploads not paused)
     */
    public record Held(boolean writable, boolean written, boolean playerWritten, boolean ownAuthor,
                       boolean editorProp, boolean archived, boolean uploadExempt, boolean canShare) {}

    public static Decision decide(Held held) {
        if (held.writable()) return Decision.REFUSE_UNSIGNED;
        if (!held.written()) return Decision.OPEN_ARCHIVE;
        boolean own = held.playerWritten() && held.ownAuthor() && !held.editorProp()
            && !held.archived() && !held.uploadExempt();
        if (!own) return Decision.KEEP;
        return held.canShare() ? Decision.UPLOAD_AND_KEEP : Decision.REFUSE_CANNOT_SHARE;
    }
}
