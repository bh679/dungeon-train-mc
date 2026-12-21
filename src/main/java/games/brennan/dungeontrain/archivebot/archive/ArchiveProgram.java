package games.brennan.dungeontrain.archivebot.archive;

import java.util.List;
import java.util.Optional;

/**
 * The Archive Bot's programs, in menu order; every program's prerequisites come before it. Each unlocks once its prerequisites are unlocked
 * and the player hands a bot the right kind of book (or a Cosmic Apple for {@link #RESET_PERKS}, or, for the last two, has sorted enough books).
 * {@link #id} is the stable key saved locally and on the relay: never rename one.
 */
public enum ArchiveProgram {
    LIFE_STATS("life_stats", true, true),
    MY_STATS("my_stats", true, true),
    LEADERBOARDS("leaderboards", true, true),
    MY_BOOKS("my_books", false, true),
    MY_READS("my_reads", true, true),
    RESET_PERKS("reset_perks", true, true),
    // Held back for now: never listed and never unlocked until shown again.
    WIKI("wiki", false, false),
    ARCHIVE("archive", false, false),
    BOARD("board", false, false);

    /** Sorted books needed for {@link #ARCHIVE} and {@link #BOARD}. */
    public static final int ARCHIVE_SORTS = 5;
    public static final int BOARD_SORTS = 50;

    private final String id;
    private final boolean built;
    private final boolean shown;

    ArchiveProgram(String id, boolean built, boolean shown) {
        this.id = id;
        this.built = built;
        this.shown = shown;
    }

    /** False for a program held back: it is left out of the menu and never unlocks. */
    public boolean shown() {
        return shown;
    }

    /** The programs on the menu, in menu order. */
    public static List<ArchiveProgram> menu() {
        return java.util.Arrays.stream(values()).filter(ArchiveProgram::shown).toList();
    }

    public String id() {
        return id;
    }

    /** False while the program's page is still to come (it unlocks, then shows "coming soon"). */
    public boolean built() {
        return built;
    }

    /** Programs that must be unlocked before this one can be. */
    public List<ArchiveProgram> prerequisites() {
        return switch (this) {
            case LIFE_STATS -> List.of();
            case MY_STATS -> List.of(LIFE_STATS);
            case LEADERBOARDS -> List.of(MY_STATS);
            case MY_BOOKS -> List.of(LEADERBOARDS);
            case MY_READS -> List.of(MY_BOOKS);
            case RESET_PERKS -> List.of(LIFE_STATS);
            case WIKI -> List.of(MY_READS);
            case ARCHIVE -> List.of(WIKI);
            case BOARD -> List.of(ARCHIVE);
        };
    }

    public static Optional<ArchiveProgram> byId(String id) {
        for (ArchiveProgram p : values()) {
            if (p.id.equals(id)) return Optional.of(p);
        }
        return Optional.empty();
    }
}
