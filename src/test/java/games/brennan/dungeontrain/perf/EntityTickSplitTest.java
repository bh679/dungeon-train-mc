package games.brennan.dungeontrain.perf;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class EntityTickSplitTest {

    @Test
    @DisplayName("top types: costliest first, mean ms per tick, cut at n")
    void formatTop() {
        Map<Object, long[]> byType = new IdentityHashMap<>();
        byType.put("item", new long[] {48_000_000L});
        byType.put("zombie", new long[] {364_000_000L});
        byType.put("skeleton", new long[] {160_000_000L});
        byType.put("bat", new long[] {1_000_000L});
        assertEquals("zombie:9.1,skeleton:4.0,item:1.2",
            EntityTickSplit.formatTop(byType, 3, 40, Object::toString));
    }

    @Test
    @DisplayName("top types: zero ticks does not divide by zero")
    void formatTopZeroTicks() {
        Map<Object, long[]> byType = new IdentityHashMap<>();
        byType.put("item", new long[] {2_000_000L});
        assertEquals("item:2.0", EntityTickSplit.formatTop(byType, 3, 0, Object::toString));
    }
}
