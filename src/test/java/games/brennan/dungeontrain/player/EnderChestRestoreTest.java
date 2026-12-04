package games.brennan.dungeontrain.player;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class EnderChestRestoreTest {

    @Test
    @DisplayName("slots map one to one; occupied ones are displaced; out of range or repeated ones skipped")
    void plan() {
        String[] chest = new String[27];
        Arrays.fill(chest, "");
        chest[4] = "old";
        List<Map.Entry<Integer, String>> targets = List.of(
            Map.entry(0, "a"), Map.entry(4, "b"), Map.entry(26, "c"), Map.entry(27, "d"), Map.entry(0, "e"));
        EnderChestRestore.Plan<String> p = EnderChestRestore.plan(targets, chest.length, i -> chest[i], String::isEmpty);
        assertEquals(Map.of(0, "a", 4, "b", 26, "c"), p.placements());
        assertEquals(List.of("old"), p.displaced());
        assertEquals(2, p.skipped());
    }

    @Test
    @DisplayName("an expanded chest takes slots up to 80")
    void expanded() {
        EnderChestRestore.Plan<String> p = EnderChestRestore.plan(List.of(Map.entry(80, "x")), 81, i -> "", String::isEmpty);
        assertEquals(Map.of(80, "x"), p.placements());
    }
}
