package games.brennan.dungeontrain.train.memorial;

import games.brennan.dungeontrain.train.memorial.MemorialLayout.Cell;
import games.brennan.dungeontrain.train.memorial.MemorialLayout.Plan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where the flowers of a memorial room go, and when its path and barrel are used. */
final class MemorialLayoutTest {

    @ParameterizedTest(name = "{0} flowers: {1} planted, {2} on the path, barrel {3}")
    @CsvSource({"1,1,0,false", "28,28,0,false", "29,29,1,false", "31,31,3,false", "32,30,3,true", "200,30,3,true"})
    void howManyGoWhere(int flowers, int planted, int onPath, boolean barrel) {
        Plan plan = MemorialLayout.plan(flowers);
        assertEquals(planted, plan.planted().size());
        assertEquals(onPath, plan.planted().stream().filter(MemorialLayout.PATH::contains).count());
        assertEquals(barrel, plan.barrel());
        assertEquals(planted, new HashSet<>(plan.planted()).size(), "a cell was planted twice");
    }

    @Test
    @DisplayName("nothing is planted on the grave, the headstone, the lectern or under the barrel")
    void takenCellsStayFree() {
        List<Cell> cells = MemorialLayout.plan(200).planted();
        assertFalse(cells.contains(MemorialLayout.LECTERN));
        assertFalse(cells.contains(MemorialLayout.HEADSTONE));
        assertFalse(cells.contains(MemorialLayout.BARREL));
        assertTrue(cells.stream().noneMatch(MemorialLayout.GRAVE::contains));
    }

    @ParameterizedTest(name = "{0} flowers: path allowed {1}")
    @CsvSource({"1,true", "28,true", "29,true", "30,false", "31,false", "32,false", "200,false"})
    void pathOnlyWithoutFlowersOnIt(int flowers, boolean allowed) {
        assertEquals(allowed, MemorialLayout.plan(flowers).walkClear());
    }

    @Test
    @DisplayName("the first flowers stand beside the grave")
    void nearestFirst() {
        for (Cell cell : MemorialLayout.plan(4).planted()) {
            assertEquals(1, Math.abs(cell.z() - 2), cell.toString());
            assertTrue(cell.x() == 3 || cell.x() == 4, cell.toString());
        }
    }

    @Test
    void longNamesTakeTwoLines() {
        assertEquals(List.of("Steve"), MemorialRoomDresser.signLines("Steve"));
        assertEquals(List.of("Longest_", "NameEver"), MemorialRoomDresser.signLines("Longest_NameEver"));
        assertEquals(List.of("LongestN", "ameEver1"), MemorialRoomDresser.signLines("LongestNameEver1"));
        assertEquals(List.of("A_LongNa", "meForAll"), MemorialRoomDresser.signLines("A_LongNameForAll"));
    }
}
