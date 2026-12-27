package games.brennan.dungeontrain.train.memorial;

import games.brennan.dungeontrain.train.memorial.MemorialLayout.Cell;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where the flowers of a memorial room go, and when its path and barrel are used. */
final class MemorialLayoutTest {

    private static final Predicate<Cell> UNDER_ARM = c -> c.x() == 5 && (c.z() == 1 || c.z() == 3);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static MemorialPlanting<Integer> plant(int flowers) {
        return MemorialPlanting.of(IntStream.range(0, flowers).boxed().toList(), c -> true, c -> false, f -> false);
    }

    private static Set<Integer> kept(MemorialPlanting<Integer> planting) {
        Set<Integer> kept = new HashSet<>(planting.standing().values());
        kept.addAll(planting.rest());
        return kept;
    }

    @ParameterizedTest(name = "{0} flowers, every {1}th short: none lost, none tall under an arm")
    @CsvSource({"10,1000", "10,3", "28,1000", "29,1000", "30,1000", "31,1000", "31,2", "32,1000", "200,1000"})
    void tallFlowersKeepClearOfTheArms(int flowers, int everyShort) {
        Predicate<Integer> tall = f -> f % everyShort != 0 || everyShort == 1000;
        MemorialPlanting<Integer> all = MemorialPlanting.of(IntStream.range(0, flowers).boxed().toList(), c -> true, UNDER_ARM, tall);
        assertEquals(flowers, kept(all).size());
        assertEquals(flowers, all.standing().size() + all.rest().size());
        all.standing().forEach((cell, flower) -> assertFalse(UNDER_ARM.test(cell) && tall.test(flower), cell.toString()));
        if (!all.rest().isEmpty()) assertFalse(all.standing().containsKey(MemorialLayout.BARREL), "the barrel stands on a flower");
    }

    @ParameterizedTest(name = "{0} flowers: {1} planted, {2} on the path, barrel {3}")
    @CsvSource({"1,1,0,false", "28,28,0,false", "29,29,1,false", "31,31,3,false", "32,30,3,true", "200,30,3,true"})
    void howManyGoWhere(int flowers, int planted, int onPath, boolean barrel) {
        MemorialPlanting<Integer> all = plant(flowers);
        assertEquals(planted, all.standing().size());
        assertEquals(onPath, all.standing().keySet().stream().filter(MemorialLayout.PATH::contains).count());
        assertEquals(barrel, !all.rest().isEmpty());
        assertEquals(flowers, kept(all).size(), "a flower was lost or planted twice");
    }

    @Test
    @DisplayName("nothing is planted on the grave, the headstone, the lectern or under the barrel")
    void takenCellsStayFree() {
        Set<Cell> cells = plant(200).standing().keySet();
        assertFalse(cells.contains(MemorialLayout.LECTERN));
        assertFalse(cells.contains(MemorialLayout.HEADSTONE));
        assertFalse(cells.contains(MemorialLayout.BARREL));
        assertTrue(cells.stream().noneMatch(MemorialLayout.GRAVE::contains));
    }

    @ParameterizedTest(name = "{0} flowers: path allowed {1}")
    @CsvSource({"1,true", "28,true", "29,true", "30,false", "31,false", "32,false", "200,false"})
    void pathOnlyWithoutFlowersOnIt(int flowers, boolean allowed) {
        assertEquals(allowed, plant(flowers).walkClear());
    }

    @Test
    @DisplayName("the first flowers stand beside the grave")
    void nearestFirst() {
        for (Cell cell : plant(4).standing().keySet()) {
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
