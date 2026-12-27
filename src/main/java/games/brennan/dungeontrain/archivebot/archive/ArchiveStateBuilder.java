package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.advancement.GlobalPlayerStats;
import games.brennan.dungeontrain.narrative.LeaderboardCategory;
import games.brennan.dungeontrain.narrative.LeaderboardPool;
import games.brennan.dungeontrain.narrative.RunStatSubject;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.player.PlayerRunState;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Builds the {@link ArchiveState} the screen shows from the server's own records. */
final class ArchiveStateBuilder {

    /** Rows per board sent with the state: as many as the tallest grid box shows. */
    private static final int PREVIEW_ROWS = 16;

    private ArchiveStateBuilder() {}

    static ArchiveState build(ServerPlayer player, ArchiveRecord record, String justUnlocked,
                              String sortKey, String sortTitle) {
        return new ArchiveState(List.copyOf(record.unlocks()), record.sortedCount(), life(player),
            lifetime(player.getUUID()), boards(player), justUnlocked, sortKey, sortTitle,
            record.printPoints(), record.request(), reads(ArchiveReadsStore.read(player.getUUID())),
            ArchiveResetEvents.view(player, record));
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

    private static List<ArchiveState.Board> boards(ServerPlayer player) {
        LeaderboardPool.noteWanted();
        // All of them now, rather than waiting on the one-at-a-time rotation; each is throttled to its TTL.
        for (LeaderboardCategory category : LeaderboardCategory.values()) LeaderboardPool.refresh(category);
        List<ArchiveState.Board> out = new java.util.ArrayList<>(WorldFirstsBoards.all(player, PREVIEW_ROWS));
        LeaderboardPool.populated().forEach(c -> out.add(board(player, c, PREVIEW_ROWS)));
        return List.copyOf(out);
    }

    /**
     * {@code category}'s first {@code limit} rows with this player's place. A player on the cached board
     * gets the place and score of their own row, so the list and the "You" line cannot disagree; anyone
     * further down gets the relay's rank.
     */
    static ArchiveState.Board board(ServerPlayer player, LeaderboardCategory category, int limit) {
        List<ArchiveState.Row> rows = ArchivePlaces.rows(LeaderboardPool.board(category).entries(),
            category::render, player.getGameProfile().getName());
        Optional<ArchiveState.Row> row = ArchivePlaces.yours(rows);
        Optional<LeaderboardPool.Standing> standing = LeaderboardPool.standing(player.getUUID(), category);
        int rank = row.map(ArchiveState.Row::place).or(() -> standing.map(LeaderboardPool.Standing::rank)).orElse(0);
        String score = row.map(ArchiveState.Row::score)
            .or(() -> standing.map(s -> category.render(s.score()))).orElse("");
        return new ArchiveState.Board(category.id(), category.headerKey(),
            category.scopeKey() == null ? "" : category.scopeKey(),
            rows.subList(0, Math.min(limit, rows.size())), rank, score);
    }

    private static ArchiveState.Stat stat(String id, long value, ArchiveState.Unit unit) {
        return new ArchiveState.Stat(id, Math.max(0L, value), unit);
    }
}
