package games.brennan.dungeontrain.discord;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BugReportItemsTest {

    private static final UUID PLAYER = new UUID(1, 2);
    private static final long NOW = 1_000_000L;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void reset() {
        BugReportItems.clear();
    }

    private static List<ItemStack> sword() {
        return List.of(new ItemStack(Items.DIAMOND_SWORD));
    }

    @Test
    @DisplayName("Picked items reach one answer, then that answer's logs, once each")
    void oneAnswerOneUpload() {
        BugReportItems.hold(PLAYER, sword(), NOW);
        assertEquals(1, BugReportItems.takeForAnswer(PLAYER, true, NOW + 50).size());
        assertEquals(0, BugReportItems.takeForAnswer(new UUID(3, 4), true, NOW + 50).size());
        assertEquals(1, BugReportItems.takeForLogs(PLAYER, NOW + 5_000).size());
        assertEquals(0, BugReportItems.takeForLogs(PLAYER, NOW + 5_000).size());
        assertEquals(0, BugReportItems.takeForAnswer(PLAYER, true, NOW + 5_000).size());
    }

    @Test
    @DisplayName("A later report without items never gets an earlier report's items")
    void laterReportClears() {
        BugReportItems.hold(PLAYER, sword(), NOW);
        BugReportItems.takeForAnswer(PLAYER, true, NOW);
        BugReportItems.takeForAnswer(PLAYER, true, NOW + 1_000);
        assertEquals(0, BugReportItems.takeForLogs(PLAYER, NOW + 2_000).size());
    }

    @Test
    @DisplayName("Items whose answer never came are dropped after the window")
    void expires() {
        BugReportItems.hold(PLAYER, sword(), NOW);
        assertEquals(0, BugReportItems.takeForAnswer(PLAYER, true, NOW + BugReportItems.ANSWER_WINDOW_MS + 1).size());
    }

    @Test
    @DisplayName("An answer that is not a bug report takes nothing")
    void otherAnswers() {
        BugReportItems.hold(PLAYER, sword(), NOW);
        assertEquals(0, BugReportItems.takeForAnswer(PLAYER, false, NOW).size());
        assertEquals(0, BugReportItems.takeForLogs(PLAYER, NOW).size());
    }

    @Test
    @DisplayName("Held items are copies: using them up afterwards changes nothing")
    void copies() {
        ItemStack bread = new ItemStack(Items.BREAD, 5);
        BugReportItems.hold(PLAYER, List.of(bread), NOW);
        bread.setCount(1);
        assertEquals(5, BugReportItems.takeForAnswer(PLAYER, true, NOW).get(0).getCount());
    }

    @Test
    @DisplayName("Labels: count only above one, Discord markdown escaped, long names clipped")
    void labels() {
        assertEquals("Elytra", BugReportItems.label("Elytra", 1));
        assertEquals("Golden Apple x3", BugReportItems.label("Golden Apple", 3));
        assertEquals("\\*\\*big\\*\\* sword", BugReportItems.label("**big**\n sword", 1));
        assertTrue(BugReportItems.label("a".repeat(200), 1).length() < 70);
    }

    @Test
    @DisplayName("The line stays within Discord's limit and counts what it left out")
    void lineIsCut() {
        assertEquals("A, B x2", BugReportItems.line(List.of("A", "B x2")));
        String cut = BugReportItems.line(Collections.nCopies(41, "x".repeat(60)));
        assertTrue(cut.length() <= BugReportItems.MAX_FIELD, cut.length() + "");
        int shown = cut.split("x{60}", -1).length - 1;
        assertTrue(cut.endsWith(", +" + (41 - shown) + " more"), cut);
    }
}
