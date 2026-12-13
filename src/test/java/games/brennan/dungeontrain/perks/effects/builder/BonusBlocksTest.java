package games.brennan.dungeontrain.perks.effects.builder;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BonusBlocksTest {

    @Test
    @DisplayName("kinds are 3 + points, none when inactive")
    void kinds() {
        assertEquals(0, BonusBlocks.kinds(0));
        assertEquals(4, BonusBlocks.kinds(1));
        assertEquals(7, BonusBlocks.kinds(4));
        assertEquals(8, BonusBlocks.kinds(5));
        assertEquals(13, BonusBlocks.kinds(10));
        assertEquals(23, BonusBlocks.kinds(20));
    }

    @Test
    @DisplayName("stack size doubles at 5, 10, 15... points and stops at a full stack")
    void stackRange() {
        assertArrayEquals(new int[] {0, 0}, BonusBlocks.stackRange(0));
        assertArrayEquals(new int[] {2, 8}, BonusBlocks.stackRange(1));
        assertArrayEquals(new int[] {2, 8}, BonusBlocks.stackRange(4));
        assertArrayEquals(new int[] {4, 16}, BonusBlocks.stackRange(5));
        assertArrayEquals(new int[] {4, 16}, BonusBlocks.stackRange(9));
        assertArrayEquals(new int[] {8, 32}, BonusBlocks.stackRange(10));
        assertArrayEquals(new int[] {16, 64}, BonusBlocks.stackRange(15));
        assertArrayEquals(new int[] {32, 64}, BonusBlocks.stackRange(20));
        assertArrayEquals(new int[] {64, 64}, BonusBlocks.stackRange(30));
        assertArrayEquals(new int[] {64, 64}, BonusBlocks.stackRange(1000));
    }

    @Test
    @DisplayName("top kinds: most counted first, ties by id, empty counts dropped")
    void topKinds() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("stone", 10);
        counts.put("oak_planks", 30);
        counts.put("glass", 10);
        counts.put("dirt", 0);
        counts.put("brick", 5);
        assertEquals(List.of("oak_planks", "glass", "stone"), BonusBlocks.topKinds(counts, 3, Function.identity()));
        assertEquals(List.of("oak_planks", "glass", "stone", "brick"), BonusBlocks.topKinds(counts, 9, Function.identity()));
        assertEquals(List.of(), BonusBlocks.topKinds(counts, 0, Function.identity()));
    }

    @Test
    @DisplayName("away means outside the carriage and the one beside it")
    void away() {
        assertEquals(0.0, BonusBlocks.outside(5, 0, 10));
        assertEquals(3.0, BonusBlocks.outside(-3, 0, 10));
        assertEquals(2.0, BonusBlocks.outside(12, 0, 10));
        assertFalse(BonusBlocks.isAway(0, 9));
        assertFalse(BonusBlocks.isAway(8.5, 9));
        assertTrue(BonusBlocks.isAway(9, 9));
    }
}
