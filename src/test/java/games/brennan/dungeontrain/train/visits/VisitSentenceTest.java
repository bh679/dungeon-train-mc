package games.brennan.dungeontrain.train.visits;

import games.brennan.dungeontrain.train.visits.VisitSentence.Kind;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The one thing each visit is remembered for, where a change was made, and the trip to the screen. */
class VisitSentenceTest {

    /** What NeoForge lets an open-screen packet carry. */
    private static final int MENU_DATA_LIMIT = 32_600;

    private static VisitRecord visit(int fuel, int placed, int broken, int gave, int took, boolean died, String area, String past) {
        return new VisitRecord("k", 1, "", "", fuel, placed, broken, gave, took, died, area, "minecraft:chest",
                "minecraft:stick", "minecraft:bread", "minecraft:creeper", past);
    }

    private static void expect(Kind kind, String subject, VisitRecord v) {
        assertEquals(new VisitSentence(kind, subject), VisitSentence.of(v));
    }

    @Test
    void picksTheBiggestThing() {
        expect(Kind.DIED, "minecraft:creeper", visit(1, 1, 1, 1, 1, true, "walls", ""));
        expect(Kind.WALLS, "", visit(1, 5, 1, 1, 1, false, "walls", ""));
        expect(Kind.ADDED, "minecraft:chest", visit(1, 1, 1, 1, 1, false, "", ""));
        expect(Kind.BROKE, "minecraft:chest", visit(1, 1, 2, 1, 1, false, "", ""));
        expect(Kind.LEFT, "minecraft:stick", visit(1, 0, 0, 1, 1, false, "", ""));
        expect(Kind.TOOK, "minecraft:bread", visit(1, 0, 0, 0, 1, false, "", ""));
        expect(Kind.FUELLED, "", visit(1, 0, 0, 0, 0, false, "", ""));
        expect(Kind.PASSED, "", visit(0, 0, 0, 0, 0, false, "", ""));
        expect(Kind.CHANGED, "", visit(0, 0, 0, 0, 0, false, "", VisitRecord.PAST_EDIT));
        assertEquals(Kind.DIED, VisitSentence.of(visit(0, 0, 0, 0, 0, false, "", VisitRecord.PAST_DEATH)).kind());
    }

    @Test
    void tellsFloorWallsAndRoofApart() {
        assertEquals(VisitArea.FLOOR, VisitArea.of(0, 0, 3, 9, 7, 7));
        assertEquals(VisitArea.ROOF, VisitArea.of(4, 6, 3, 9, 7, 7));
        assertEquals(VisitArea.WALLS, VisitArea.of(8, 3, 3, 9, 7, 7));
        assertEquals(VisitArea.WALLS, VisitArea.of(4, 3, 0, 9, 7, 7));
        assertEquals(VisitArea.INSIDE, VisitArea.of(4, 1, 3, 9, 7, 7));
    }

    @Test
    void aFullLogbookFitsTheOpenScreenPacket() {
        LogbookEntry longest = new LogbookEntry(Long.MAX_VALUE, "A234567890123456", true, 9999,
                new VisitSentence(Kind.LEFT, "minecraft:" + "a".repeat(54)));
        List<LogbookEntry> sent = Collections.nCopies(VisitRecord.MAX_VISITS, longest);
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
        LogbookEntry.writeAll(buf, sent);
        assertTrue(buf.readableBytes() < MENU_DATA_LIMIT / 2, "was " + buf.readableBytes());
        assertEquals(sent, LogbookEntry.readAll(buf));
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void neverSendsAnotherWorldsNameUnchecked() {
        VisitRecord v = new VisitRecord("", 1, "ab", "\u00a7cRed", 0, 0, 0, 0, 0, false, "", "", "", "", "", "");
        assertEquals("", LogbookEntry.all(List.of(new VisitLog.Line(v, false))).getFirst().name());
    }
}
