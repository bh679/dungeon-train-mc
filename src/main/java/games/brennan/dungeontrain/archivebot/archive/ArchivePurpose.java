package games.brennan.dungeontrain.archivebot.archive;

import java.util.Optional;

/**
 * What a book is for, as the Archivist Society sorts it. {@link #id} is saved on the relay: never
 * rename one.
 */
public enum ArchivePurpose {
    DT_LORE("dt_lore"),
    PASSENGER_MESSAGES("passenger_messages"),
    PASSENGER_ADVICE("passenger_advice"),
    STORYTELLING("storytelling"),
    CARRIAGE_INFO("carriage_info"),
    DEVELOPER("developer"),
    MENTIONS_TAS("mentions_tas"),
    /** The player typed their own answer; the words travel beside it ({@link ArchiveNote}). */
    OTHER("other");

    private final String id;

    ArchivePurpose(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static Optional<ArchivePurpose> byId(String id) {
        for (ArchivePurpose p : values()) {
            if (p.id.equals(id)) return Optional.of(p);
        }
        return Optional.empty();
    }
}
