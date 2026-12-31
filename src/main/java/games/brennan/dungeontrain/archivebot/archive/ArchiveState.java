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
 * @param reset        the Reset perks page: the price and what is handed in
 */
public record ArchiveState(List<String> unlocks, int sortedCount, List<Stat> life, List<Stat> lifetime,
                           List<Board> boards, String justUnlocked, String sortKey, String sortTitle,
                           int printPoints, ArchivePrintRequest request, List<Read> reads, Reset reset) {

    /** Most My Reads rows sent to the screen. */
    public static final int MAX_READS = 200;

    /** Most rows of one leaderboard sent to the screen. */
    public static final int MAX_BOARD_ROWS = 100;

    /** Most rows of a world firsts board, which lists every advancement. */
    public static final int MAX_WIRE_ROWS = 1000;

    /** Longest perk id, as Dungeon Perks' own packets have it. */
    public static final int MAX_PERK_ID = 64;

    /** Most booked reversals sent to the screen: far more than anyone has levels. */
    static final int MAX_REVERSALS = 4096;

    static final int MAX_LIST = 64;
    public static final int MAX_STRING = 256;

    /** How a number reads: a count, a duration in seconds, or blocks. */
    public enum Unit { COUNT, SECONDS, BLOCKS }

    public record Stat(String id, long value, Unit unit) {}

    /**
     * A leaderboard row: {@code place} is shared by equal scores, {@code you} marks the reader's own.
     * {@code extra} is a third column only the world firsts boards use ({@link WorldFirsts}), else "".
     */
    public record Row(int place, String name, String score, boolean you, String extra) {

        public Row(int place, String name, String score, boolean you) {
            this(place, name, score, you, "");
        }
    }

    /**
     * A leaderboard, best row first: the first few in the state, all of them once opened.
     * {@code count} of {@code total} is the figure in a world firsts board's top box, else 0 of 0.
     */
    public record Board(String id, String headerKey, String scopeKey, List<Row> top, int yourRank, String yourScore,
                        int count, int total) {

        public Board(String id, String headerKey, String scopeKey, List<Row> top, int yourRank, String yourScore) {
            this(id, headerKey, scopeKey, top, yourRank, yourScore, 0, 0);
        }

        public Board {
            int cap = maxRows(id);
            top = List.copyOf(top.size() > cap ? top.subList(0, cap) : top);
        }

        /** A leaderboard shows its first {@link #MAX_BOARD_ROWS}; a world firsts board lists everything. */
        static int maxRows(String boardId) {
            return WorldFirsts.isFirstsBoard(boardId) ? MAX_WIRE_ROWS : MAX_BOARD_ROWS;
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
                buf.writeUtf(r.extra(), MAX_STRING);
            }
            buf.writeVarInt(yourRank);
            buf.writeUtf(yourScore, MAX_STRING);
            buf.writeVarInt(count);
            buf.writeVarInt(total);
        }

        public static Board read(FriendlyByteBuf buf) {
            String id = buf.readUtf(MAX_STRING);
            String header = buf.readUtf(MAX_STRING);
            String scope = buf.readUtf(MAX_STRING);
            int n = buf.readVarInt();
            if (n < 0 || n > maxRows(id)) throw new IllegalArgumentException("archive board too long: " + n);
            List<Row> top = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                top.add(new Row(buf.readVarInt(), buf.readUtf(MAX_STRING), buf.readUtf(MAX_STRING), buf.readBoolean(),
                    buf.readUtf(MAX_STRING)));
            }
            return new Board(id, header, scope, top, buf.readVarInt(), buf.readUtf(MAX_STRING),
                buf.readVarInt(), buf.readVarInt());
        }
    }

    /** A My Reads row: {@code up} is its up-votes, or -1 when unknown. */
    public record Read(String key, String title, String author, int up, boolean printable) {}

    /**
     * The Reset perks page. {@code offRecord}: this run is Free Play or Test mode, which can neither pay nor reset.
     *
     * @param used      Advancement Points used
     * @param apples    Cosmic Apples handed in, of {@code applesNeed}
     * @param booksDone books of the price handed in, of {@code booksNeed}
     * @param lines     what makes up those books, one line per item
     * @param tally     every Cosmic Apple handed in and not spent, which single reversals are paid from
     * @param reversals perk levels booked for reversal, a perk id for each
     */
    public record Reset(int used, int apples, int applesNeed, int booksDone, int booksNeed,
                        List<ArchiveResetPrice.Line> lines, boolean offRecord, boolean booked,
                        int tally, List<String> reversals) {

        public Reset {
            lines = List.copyOf(lines);
            reversals = List.copyOf(reversals.size() > MAX_REVERSALS ? reversals.subList(0, MAX_REVERSALS) : reversals);
        }

        public boolean paid() {
            return used > 0 && apples >= applesNeed && booksDone >= booksNeed;
        }

        void write(FriendlyByteBuf buf) {
            buf.writeVarInt(used);
            buf.writeVarInt(apples);
            buf.writeVarInt(applesNeed);
            buf.writeVarInt(booksDone);
            buf.writeVarInt(booksNeed);
            writeList(buf, lines, (b, l) -> {
                b.writeEnum(l.item());
                b.writeVarInt(l.amount());
                b.writeVarInt(l.have());
            });
            buf.writeBoolean(offRecord);
            buf.writeBoolean(booked);
            buf.writeVarInt(tally);
            buf.writeVarInt(reversals.size());
            for (String id : reversals) buf.writeUtf(id, MAX_PERK_ID);
        }

        static Reset read(FriendlyByteBuf buf) {
            return new Reset(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                readList(buf, b -> new ArchiveResetPrice.Line(b.readEnum(ArchiveResetItem.class), b.readVarInt(), b.readVarInt())),
                buf.readBoolean(), buf.readBoolean(), buf.readVarInt(), readReversals(buf));
        }

        private static List<String> readReversals(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            if (n < 0 || n > MAX_REVERSALS) throw new IllegalArgumentException("archive reversals too long: " + n);
            List<String> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) out.add(buf.readUtf(MAX_PERK_ID));
            return out;
        }
    }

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
        reset.write(buf);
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
            points, request, reads, Reset.read(buf));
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
