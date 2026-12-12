package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.advancement.GlobalPlayerStats;
import games.brennan.dungeontrain.narrative.LeaderboardCategory;
import games.brennan.dungeontrain.narrative.LeaderboardPool;
import games.brennan.dungeontrain.narrative.RunStatSubject;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.player.PlayerRunState;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Builds the {@link ArchiveState} the screen shows from the server's own records. */
final class ArchiveStateBuilder {

    private static final int TOP_ROWS = 3;
    private static final int MAX_BOARDS = 12;

    private ArchiveStateBuilder() {}

    static ArchiveState build(ServerPlayer player, ArchiveRecord record, String justUnlocked,
                              String sortKey, String sortTitle) {
        return new ArchiveState(List.copyOf(record.unlocks()), record.sortedCount(), life(player),
            lifetime(player.getUUID()), boards(player.getUUID()), justUnlocked, sortKey, sortTitle,
            record.printPoints(), record.booksToNextPoint(), reads(ArchiveReadsStore.read(player.getUUID())));
    }

    /** My Reads rows, newest first, with up-votes the relay has told us about. */
    static List<ArchiveState.Read> reads(ArchiveReads reads) {
        List<ArchiveRead> rows = reads.rows();
        int n = Math.min(rows.size(), ArchiveState.MAX_READS);
        java.util.ArrayList<ArchiveState.Read> out = new java.util.ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            ArchiveRead r = rows.get(i);
            out.add(new ArchiveState.Read(r.key(), r.title(), r.author(),
                ArchiveBookLookup.upVotes(r.bookType(), r.bookId()), r.printable()));
        }
        return out;
    }

    private static List<ArchiveState.Stat> life(ServerPlayer player) {
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        return List.of(
            stat("carriages", RunStatSubject.CARRIAGE.value(run), ArchiveState.Unit.COUNT),
            stat("distance", RunStatSubject.DISTANCE.value(run), ArchiveState.Unit.BLOCKS),
            stat("time_aboard", RunStatSubject.PLAYTIME.value(run), ArchiveState.Unit.SECONDS),
            stat("mobs", RunStatSubject.MOB_KILLS.value(run), ArchiveState.Unit.COUNT),
            stat("books_read", RunStatSubject.BOOKS_READ.value(run), ArchiveState.Unit.COUNT),
            stat("chests", RunStatSubject.CHESTS.value(run), ArchiveState.Unit.COUNT),
            stat("friends", RunStatSubject.FRIENDS.value(run), ArchiveState.Unit.COUNT),
            stat("photos", RunStatSubject.PHOTOS.value(run), ArchiveState.Unit.COUNT),
            stat("echoes", RunStatSubject.ECHOES.value(run), ArchiveState.Unit.COUNT),
            stat("damage_taken", RunStatSubject.DAMAGE_TAKEN.value(run), ArchiveState.Unit.COUNT));
    }

    private static List<ArchiveState.Stat> lifetime(UUID id) {
        return List.of(
            stat("lives", GlobalPlayerStats.totalGames(id), ArchiveState.Unit.COUNT),
            stat("carriages", GlobalPlayerStats.totalCarriages(id), ArchiveState.Unit.COUNT),
            stat("distance", (long) GlobalPlayerStats.distanceBlocks(id), ArchiveState.Unit.BLOCKS),
            stat("time_aboard", GlobalPlayerStats.trainTicks(id) / 20L, ArchiveState.Unit.SECONDS),
            stat("mobs", GlobalPlayerStats.totalMobKills(id), ArchiveState.Unit.COUNT),
            stat("books_read", GlobalPlayerStats.totalBooks(id), ArchiveState.Unit.COUNT),
            stat("books_written", GlobalPlayerStats.totalBooksWritten(id), ArchiveState.Unit.COUNT),
            stat("chests", GlobalPlayerStats.totalContainers(id), ArchiveState.Unit.COUNT),
            stat("friends", GlobalPlayerStats.totalFriends(id), ArchiveState.Unit.COUNT),
            stat("echoes", GlobalPlayerStats.totalEchos(id), ArchiveState.Unit.COUNT));
    }

    private static List<ArchiveState.Board> boards(UUID id) {
        LeaderboardPool.noteWanted();
        List<ArchiveState.Board> out = new ArrayList<>();
        for (LeaderboardCategory category : LeaderboardPool.populated()) {
            if (out.size() >= MAX_BOARDS) break;
            LeaderboardPool.Board board = LeaderboardPool.board(category);
            List<ArchiveState.Row> top = board.entries().stream().limit(TOP_ROWS)
                .map(e -> new ArchiveState.Row(e.name(), category.render(e.score()))).toList();
            Optional<LeaderboardPool.Standing> you = LeaderboardPool.standing(id, category);
            out.add(new ArchiveState.Board(category.headerKey(),
                category.scopeKey() == null ? "" : category.scopeKey(), top,
                you.map(LeaderboardPool.Standing::rank).orElse(0),
                you.map(s -> category.render(s.score())).orElse("")));
        }
        return out;
    }

    private static ArchiveState.Stat stat(String id, long value, ArchiveState.Unit unit) {
        return new ArchiveState.Stat(id, Math.max(0L, value), unit);
    }
}
