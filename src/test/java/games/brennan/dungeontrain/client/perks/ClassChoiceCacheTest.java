package games.brennan.dungeontrain.client.perks;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ClassChoiceCacheTest {

    private final AtomicInteger reads = new AtomicInteger();
    private final ClassChoiceCache cache = new ClassChoiceCache(() -> {
        reads.incrementAndGet();
        return Map.of("a", Set.of("mage"), "b", Set.of("rogue"));
    });

    @Test
    void peekBeforeLoadDoesNoIo() {
        assertFalse(cache.peek("a").loaded());
        assertEquals(0, reads.get());
    }

    @Test
    void fileIsReadOnceOverManyCalls() {
        for (int i = 0; i < 100; i++) {
            cache.get("a");
            cache.peek("a");
            cache.prime();
        }
        assertEquals(1, reads.get());
        assertEquals(Optional.of(Set.of("mage")), cache.peek("a").hidden());
        assertEquals(Optional.empty(), cache.peek("nobody").hidden());
        assertTrue(cache.peek("nobody").loaded());
    }

    @Test
    void putShowsAtOnceAndKeepsOthers() {
        Set<String> live = new HashSet<>(Set.of("warrior"));
        Map<String, Set<String>> written = cache.put("a", live);
        live.add("changed later");
        assertEquals(Set.of("warrior"), cache.peek("a").hidden().orElseThrow());
        assertEquals(Set.of("rogue"), written.get("b"));
    }

    @Test
    void latePrimeKeepsAPut() {
        cache.put("a", Set.of("warrior"));
        cache.prime();
        assertEquals(Set.of("warrior"), cache.peek("a").hidden().orElseThrow());
        assertEquals(1, reads.get());
    }

    @Test
    void clearForcesAReload() {
        cache.get("a");
        cache.clear();
        assertFalse(cache.peek("a").loaded());
        cache.get("a");
        assertEquals(2, reads.get());
    }
}
