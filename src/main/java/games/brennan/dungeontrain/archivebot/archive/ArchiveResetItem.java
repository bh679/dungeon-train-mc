package games.brennan.dungeontrain.archivebot.archive;

import java.util.Optional;

/**
 * Something the Archive Bots may ask for in the "books" half of a perk reset ({@link ArchiveResetPrice}).
 * {@link #id} is saved, so it is never renamed.
 */
public enum ArchiveResetItem {
    LETTER("letter"),
    TALLY("tally"),
    OWN("own"),
    NOTE("note"),
    START("start"),
    /** Any signed book. Last of the signed books: a book fills a line of its own kind first. */
    ANY("any"),
    QUILL("quill"),
    BOOK("book"),
    INK("ink"),
    GLOW("glow"),
    PAPER("paper"),
    LEATHER("leather");

    private final String id;

    ArchiveResetItem(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    /** The kinds asked for one at a time; every other kind only comes as a print request. */
    static final java.util.List<ArchiveResetItem> SINGLES =
        java.util.List.of(ANY, LETTER, TALLY, OWN, NOTE, START, QUILL);

    public static Optional<ArchiveResetItem> byId(String id) {
        for (ArchiveResetItem i : values()) if (i.id.equals(id)) return Optional.of(i);
        return Optional.empty();
    }
}
