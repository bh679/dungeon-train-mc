package games.brennan.dungeontrain.world;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LowDiskCheckTest {

    private final List<Runnable> background = new ArrayList<>();
    private final LowDiskCheck check = new LowDiskCheck(background::add);
    private int warnings;

    @Test
    void theAnswerIsNotWaitedFor() {
        check.ask(() -> true, () -> warnings++);
        assertEquals(0, warnings);
        assertEquals(-1, check.lastMs());
        background.get(0).run();
        assertEquals(1, warnings);
        assertTrue(check.lastMs() >= 0);
    }

    @Test
    void enoughSpaceWarnsNobody() {
        check.ask(() -> false, () -> warnings++);
        background.get(0).run();
        assertEquals(0, warnings);
    }

    @Test
    void oneQuestionAtATimeAndAFailedOneIsNotTheLast() {
        check.ask(() -> {
            throw new IllegalStateException("drive gone");
        }, () -> warnings++);
        check.ask(() -> true, () -> warnings++);
        assertEquals(1, background.size());
        background.get(0).run();
        check.ask(() -> true, () -> warnings++);
        background.get(1).run();
        assertEquals(1, warnings);
    }
}
