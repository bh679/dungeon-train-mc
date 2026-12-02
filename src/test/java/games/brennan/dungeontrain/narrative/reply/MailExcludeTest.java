package games.brennan.dungeontrain.narrative.reply;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MailExcludeTest {

    @Test
    void heldComeFirstThenTheRestEachOldestFirst() {
        List<Integer> out = MailExclude.build(Set.of(30, 10, 20), List.of(25, 5, 10), 100);
        assertEquals(List.of(10, 20, 30, 5, 25), out, "held ascending, then the others ascending, no repeats");
    }

    @Test
    void theCapKeepsHeldAndTheOldest() {
        List<Integer> held = new ArrayList<>();
        for (int i = 5000; i > 0; i--) held.add(i);
        List<Integer> out = MailExclude.build(held, List.of(1_000_000), MailExclude.MAX);
        assertEquals(MailExclude.MAX, out.size());
        assertEquals(1, out.get(0), "oldest held first: the relay scans from the oldest id");
        assertEquals(MailExclude.MAX, out.get(MailExclude.MAX - 1));
        assertTrue(!out.contains(1_000_000), "held fill the cap before anything else");
    }

    @Test
    void junkIdsAreDropped() {
        assertEquals(List.of(3), MailExclude.build(java.util.Arrays.asList(0, -1, null, 3), null, 10));
    }
}
