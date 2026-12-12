package games.brennan.dungeontrain.archivebot.archive;

import java.util.EnumSet;
import java.util.Set;

/**
 * What a handed-over book proves, as plain facts, and which programs it qualifies for. Pure, so the
 * rules are unit-tested without items; {@code ArchiveBotBookEvents} reads the facts off the stack.
 */
public record ArchiveBookKind(boolean statBook, boolean tallyBook, boolean ownBook, boolean alreadyRead,
                              boolean wikiBook) {

    /** Programs this book qualifies for. Any book qualifies for Life stats. */
    public Set<ArchiveProgram> qualifies() {
        Set<ArchiveProgram> out = EnumSet.of(ArchiveProgram.LIFE_STATS);
        if (statBook) out.add(ArchiveProgram.MY_STATS);
        if (tallyBook) out.add(ArchiveProgram.LEADERBOARDS);
        if (ownBook) out.add(ArchiveProgram.MY_BOOKS);
        if (alreadyRead) out.add(ArchiveProgram.MY_READS);
        if (wikiBook) out.add(ArchiveProgram.WIKI);
        return out;
    }
}
