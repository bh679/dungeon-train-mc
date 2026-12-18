package games.brennan.dungeontrain.hack;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HackItemNamesTest {

    @Test
    void listsDistinctNamesAndCountsTheRest() {
        assertEquals("Elytra", HackItemNames.list(List.of("Elytra")));
        assertEquals("Elytra, Diamond Sword", HackItemNames.list(List.of("Elytra", "Diamond Sword", "Elytra")));
        assertEquals("A, B, C, D, E +2", HackItemNames.list(List.of("A", "B", "C", "D", "E", "F", "G")));
        assertEquals("Elytra +1", HackItemNames.list(List.of("Elytra", "")));
    }

    @Test
    void noNamesGiveAnEmptyList() {
        assertEquals("", HackItemNames.list(List.of()));
        assertEquals("", HackItemNames.list(Arrays.asList("", null, "§c")));
    }

    @Test
    void namesAreCleanedAndCut() {
        assertEquals("Evil Sword", HackItemNames.clean("§4§lEvil\nSword"));
        String longName = HackItemNames.clean("x".repeat(80));
        assertEquals(HackItemNames.MAX_CHARS, longName.length());
        assertTrue(longName.endsWith("..."));
        assertEquals("", HackItemNames.clean(null));
    }
}
