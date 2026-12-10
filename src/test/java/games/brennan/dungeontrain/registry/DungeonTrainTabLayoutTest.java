package games.brennan.dungeontrain.registry;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class DungeonTrainTabLayoutTest {

    @Test
    void padsEachRowToTheGridWithGapsInPlace() {
        List<List<Boolean>> rows = List.of(List.of(true, true, false, true), List.of(true));
        List<String> out = DungeonTrainTabLayout.padded(rows, List.of("a", "b", "c", "d"), "");
        List<String> expected = new ArrayList<>(List.of("a", "b", "", "c", "", "", "", "", ""));
        expected.addAll(List.of("d", "", "", "", "", "", "", "", ""));
        assertEquals(expected, out);
    }

    @Test
    void leavesTheListAloneWhenTheCountDoesNotMatch() {
        List<String> items = List.of("a", "b");
        assertSame(items, DungeonTrainTabLayout.padded(List.of(List.of(true)), items, ""));
    }
}
