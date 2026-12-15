package games.brennan.dungeontrain.archivebot.archive;

import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Everything the archive screen shows, sent server to client when it opens or changes. Immutable.
 *
 * @param unlocks      unlocked program ids
 * @param sortedCount  books this player has sorted
 * @param life         this life's numbers (Life stats)
 * @param lifetime     every life's numbers (My stats)
 * @param boards       leaderboards with their top rows and this player's place
 * @param justUnlocked a program unlocked by the action that sent this, or "" (shows the unlock screen)
 * @param sortKey      a book waiting to be sorted, or "" (shows the sort prompt)
 * @param sortTitle    that book's title, for the prompt
 * @param printPoints  print points to spend (My Reads)
 * @param request      what the bots ask for the next print, with how many are handed in
 * @param reads        books this player has read, newest first (at most {@link #MAX_READS})
 */
public record ArchiveState(List<String> unlocks, int sortedCount, List<Stat> life, List<Stat> lifetime,
                           List<Board> boards, String justUnlocked, String sortKey, String sortTitle,
                           int printPoints, ArchivePrintRequest request, List<Read> reads) {

    /** Most My Reads rows sent to the screen. */
    public static final int MAX_READS = 200;

    /** Most rows of one leaderboard sent to the screen. */
    public static final int MAX_BOARD_ROWS = 100;

    static final int MAX_LIST = 64;
    public static final int MAX_STRING = 256;

    /** How a number reads: a count, a duration in seconds, or blocks. */
    public enum Unit { COUNT, SECONDS, BLOCKS }

    public record Stat(String id, long value, Unit unit) {}

    /** A leaderboard row: {@code place} is shared by equal scores, {@code you} marks the reader's own. */
    public record Row(int place, String name, String score, boolean you) {}

    /** A leaderboard, best row first: the first few in the state, all of them once opened. */
    public record Board(String id, String headerKey, String scopeKey, List<Row> top, int yourRank, String yourScore) {

        public Board {
            top = List.copyOf(top.size() > MAX_BOARD_ROWS ? top.subList(0, MAX_BOARD_ROWS) : top);
        }

        public void write(FriendlyByteBuf buf) {
            buf.writeUtf(id, MAX_STRING);
            buf.writeUtf(headerKey, MAX_STRING);
            buf.writeUtf(scopeKey, MAX_STRING);
            buf.writeVarInt(top.size());
            for (Row r : top) {
                buf.writeVarInt(r.place());
                buf.writeUtf(r.name(), MAX_STRING);
                buf.writeUtf(r.score(), MAX_STRING);
                buf.writeBoolean(r.you());
            }
            buf.writeVarInt(yourRank);
            buf.writeUtf(yourScore, MAX_STRING);
        }

        public static Board read(FriendlyByteBuf buf) {
            String id = buf.readUtf(MAX_STRING);
            String header = buf.readUtf(MAX_STRING);
            String scope = buf.readUtf(MAX_STRING);
            int n = buf.readVarInt();
            if (n < 0 || n > MAX_BOARD_ROWS) throw new IllegalArgumentException("archive board too long: " + n);
            List<Row> top = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                top.add(new Row(buf.readVarInt(), buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING), buf.readBoolean()));
            }
            return new Board(id, header, scope, top, buf.readVarInt(), buf.readUtf(MAX_STRING));
        }
    }

    /** A My Reads row: {@code up} is its up-votes, or -1 when unknown. */
    public record Read(String key, String title, String author, int up, boolean printable) {}

    public ArchiveState {
        unlocks = List.copyOf(unlocks);
        life = List.copyOf(life);
        lifetime = List.copyOf(lifetime);
        boards = List.copyOf(boards);
        reads = List.copyOf(reads.size() > MAX_READS ? reads.subList(0, MAX_READS) : reads);
    }

    public Set<ArchiveProgram> programs() {
        Set<ArchiveProgram> out = EnumSet.noneOf(ArchiveProgram.class);
        for (String id : unlocks) ArchiveProgram.byId(id).ifPresent(out::add);
        return out;
    }

    public void write(FriendlyByteBuf buf) {
        writeList(buf, unlocks, (b, s) -> b.writeUtf(s, MAX_STRING));
        buf.writeVarInt(sortedCount);
        writeList(buf, life, ArchiveState::writeStat);
        writeList(buf, lifetime, ArchiveState::writeStat);
        writeList(buf, boards, (b, board) -> board.write(b));
        buf.writeUtf(justUnlocked, MAX_STRING);
        buf.writeUtf(sortKey, MAX_STRING);
        buf.writeUtf(sortTitle, MAX_STRING);
        buf.writeVarInt(printPoints);
        buf.writeUtf(request.item(), MAX_STRING);
        buf.writeVarInt(request.amount());
        buf.writeVarInt(request.have());
        buf.writeVarInt(reads.size());
        for (Read r : reads) {
            buf.writeUtf(r.key(), MAX_STRING);
            buf.writeUtf(r.title(), MAX_STRING);
            buf.writeUtf(r.author(), MAX_STRING);
            buf.writeVarInt(r.up() + 1);
            buf.writeBoolean(r.printable());
        }
    }

    public static ArchiveState read(FriendlyByteBuf buf) {
        List<String> unlocks = readList(buf, b -> b.readUtf(MAX_STRING));
        int sorted = buf.readVarInt();
        List<Stat> life = readList(buf, ArchiveState::readStat);
        List<Stat> lifetime = readList(buf, ArchiveState::readStat);
        List<Board> boards = readList(buf, Board::read);
        String justUnlocked = buf.readUtf(MAX_STRING);
        String sortKey = buf.readUtf(MAX_STRING);
        String sortTitle = buf.readUtf(MAX_STRING);
        int points = buf.readVarInt();
        ArchivePrintRequest request = new ArchivePrintRequest(buf.readUtf(MAX_STRING), buf.readVarInt(), buf.readVarInt());
        int n = buf.readVarInt();
        if (n < 0 || n > MAX_READS) throw new IllegalArgumentException("archive reads too long: " + n);
        List<Read> reads = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            reads.add(new Read(buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING),
                buf.readVarInt() - 1, buf.readBoolean()));
        }
        return new ArchiveState(unlocks, sorted, life, lifetime, boards, justUnlocked, sortKey, sortTitle,
            points, request, reads);
    }

    private static void writeStat(FriendlyByteBuf buf, Stat s) {
        buf.writeUtf(s.id(), MAX_STRING);
        buf.writeVarLong(s.value());
        buf.writeEnum(s.unit());
    }

    private static Stat readStat(FriendlyByteBuf buf) {
        return new Stat(buf.readUtf(MAX_STRING), buf.readVarLong(), buf.readEnum(Unit.class));
    }

    private static <T> void writeList(FriendlyByteBuf buf, List<T> list, java.util.function.BiConsumer<FriendlyByteBuf, T> w) {
        int n = Math.min(list.size(), MAX_LIST);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) w.accept(buf, list.get(i));
    }

    private static <T> List<T> readList(FriendlyByteBuf buf, Function<FriendlyByteBuf, T> r) {
        int n = buf.readVarInt();
        if (n < 0 || n > MAX_LIST) throw new IllegalArgumentException("archive list too long: " + n);
        List<T> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(r.apply(buf));
        return out;
    }
}
