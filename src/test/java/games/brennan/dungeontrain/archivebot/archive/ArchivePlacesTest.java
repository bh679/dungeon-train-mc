package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.narrative.LeaderboardCategory;
import games.brennan.dungeontrain.narrative.LeaderboardPool.Entry;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchivePlacesTest {

    private static List<ArchiveState.Row> rows(String you, Entry... entries) {
        return ArchivePlaces.rows(List.of(entries), Long::toString, you);
    }

    @Test
    void equalScoresShareAPlace() {
        List<ArchiveState.Row> rows = rows("", new Entry("a", 9), new Entry("b", 5), new Entry("c", 5), new Entry("d", 1));
        assertEquals(List.of(1, 2, 2, 4), rows.stream().map(ArchiveState.Row::place).toList());
    }

    @Test
    void readersOwnRowIsMarked() {
        List<ArchiveState.Row> rows = rows("zantek2", new Entry("a", 9), new Entry("Zantek2", 5));
        assertEquals(2, ArchivePlaces.yours(rows).orElseThrow().place());
        assertTrue(ArchivePlaces.yours(rows("nobody", new Entry("a", 9))).isEmpty());
        assertTrue(rows("a").isEmpty());
    }

    @Test
    void everyBoardFitsInTheState() {
        assertTrue(LeaderboardCategory.values().length <= ArchiveState.MAX_LIST,
            "more boards than the state carries: raise MAX_LIST");
    }

    @Test
    void aFullBoardSurvivesTheWire() {
        Entry[] entries = IntStream.range(0, ArchiveState.MAX_BOARD_ROWS + 5)
            .mapToObj(i -> new Entry("p" + i, 1000 - i)).toArray(Entry[]::new);
        ArchiveState.Board sent = new ArchiveState.Board("lives", "h", "s", rows("p3", entries), 4, "997");
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        sent.write(buf);
        assertEquals(sent, ArchiveState.Board.read(buf));
        assertEquals(ArchiveState.MAX_BOARD_ROWS, sent.top().size());
        assertEquals(0, buf.readableBytes());
    }
}
