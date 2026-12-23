package games.brennan.dungeontrain.client.loadingnews;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChangelogStatsTest {

    @Test
    @DisplayName("the build put real numbers in the jar")
    void shippedNumbersLoad() {
        ChangelogStats stats = ChangelogStats.get().orElseThrow();
        assertTrue(stats.changes() > 2000, "changes: " + stats.changes());
        assertTrue(stats.months() >= 8, "months: " + stats.months());
    }

    @Test
    @DisplayName("a missing or zero number is refused")
    void badNumbersRefused() {
        assertThrows(RuntimeException.class, () -> ChangelogStats.parse("{\"changes\":5,\"months\":1}"));
        assertThrows(RuntimeException.class, () -> ChangelogStats.parse("{\"changes\":0,\"months\":1,\"per_day\":1}"));
        assertThrows(RuntimeException.class, () -> ChangelogStats.parse("nonsense"));
    }

    @Test
    @DisplayName("the change count is grouped for the player's language, with plain spaces")
    void groupedPerLanguage() {
        ChangelogStats stats = ChangelogStats.parse("{\"changes\":2724,\"months\":8,\"per_day\":11}");
        assertEquals("2,724", stats.changesText("en_us"));
        assertEquals("2.724", stats.changesText("de_de"));
        assertEquals("2 724", stats.changesText("fr_fr"));
        assertEquals("2 724", stats.changesText("ru_ru"));
    }
}
