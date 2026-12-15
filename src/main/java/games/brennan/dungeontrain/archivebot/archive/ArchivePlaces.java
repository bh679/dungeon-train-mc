package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.narrative.LeaderboardPool;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.LongFunction;

/** Numbers a leaderboard's rows for the archive screen: equal scores share a place, and the reader's row is marked. */
final class ArchivePlaces {

    private ArchivePlaces() {}

    /** {@code entries} (best first) as screen rows, {@code playerName}'s own marked. */
    static List<ArchiveState.Row> rows(List<LeaderboardPool.Entry> entries, LongFunction<String> render, String playerName) {
        List<ArchiveState.Row> out = new ArrayList<>(entries.size());
        int place = 0;
        for (int i = 0; i < entries.size(); i++) {
            LeaderboardPool.Entry e = entries.get(i);
            if (i == 0 || e.score() != entries.get(i - 1).score()) place = i + 1;
            out.add(new ArchiveState.Row(place, e.name(), render.apply(e.score()), e.name().equalsIgnoreCase(playerName)));
        }
        return List.copyOf(out);
    }

    static Optional<ArchiveState.Row> yours(List<ArchiveState.Row> rows) {
        return rows.stream().filter(ArchiveState.Row::you).findFirst();
    }
}
