package games.brennan.dungeontrain.trainperks;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PendingLiveCopyTest {

    private static final UUID OWNER = new UUID(1, 2);
    private static final UUID GUEST = new UUID(3, 4);

    @AfterEach
    void clear() {
        PendingLiveCopy.set(null);
        PendingLiveCopy.worldLoaded(false);
    }

    @Test
    @DisplayName("a new test world copies once, for the player who asked")
    void once() {
        PendingLiveCopy.set(new PendingLiveCopy.Request(OWNER, "survival|hard"));
        PendingLiveCopy.worldLoaded(true);
        assertFalse(PendingLiveCopy.takeAdvancements(GUEST));
        assertEquals(Optional.empty(), PendingLiveCopy.takeChest(GUEST));
        assertTrue(PendingLiveCopy.takeAdvancements(OWNER));
        assertEquals(Optional.of("survival|hard"), PendingLiveCopy.takeChest(OWNER));
        assertFalse(PendingLiveCopy.takeAdvancements(OWNER));
        assertEquals(Optional.empty(), PendingLiveCopy.takeChest(OWNER));
    }

    @Test
    @DisplayName("any other world drops the answer, so it never reaches a later one")
    void droppedByOtherWorlds() {
        PendingLiveCopy.set(new PendingLiveCopy.Request(OWNER, "survival"));
        PendingLiveCopy.worldLoaded(false);
        assertFalse(PendingLiveCopy.takeAdvancements(OWNER));
        PendingLiveCopy.worldLoaded(true);
        assertFalse(PendingLiveCopy.takeAdvancements(OWNER));
        assertEquals(Optional.empty(), PendingLiveCopy.takeChest(OWNER));
    }

    @Test
    @DisplayName("nothing is copied before the world has loaded")
    void notBeforeLoad() {
        PendingLiveCopy.set(new PendingLiveCopy.Request(OWNER, "survival"));
        assertFalse(PendingLiveCopy.takeAdvancements(OWNER));
    }

    @Test
    @DisplayName("a rehearsal is taken once, covers the advancements, and leaves the chest for later")
    void rehearsal() {
        PendingLiveCopy.set(new PendingLiveCopy.Request(OWNER, "survival").asRehearsal());
        assertEquals(Optional.empty(), PendingLiveCopy.takeRehearsal(), "not before the world loads");
        PendingLiveCopy.worldLoaded(true);
        assertEquals(Optional.of(OWNER), PendingLiveCopy.takeRehearsal());
        assertEquals(Optional.empty(), PendingLiveCopy.takeRehearsal());
        assertFalse(PendingLiveCopy.takeAdvancements(OWNER));
        assertEquals(Optional.of("survival"), PendingLiveCopy.takeChest(OWNER));
    }

    @Test
    @DisplayName("a plain copy is no rehearsal, and a rehearsal never reaches another world")
    void noRehearsal() {
        PendingLiveCopy.set(new PendingLiveCopy.Request(OWNER, "survival"));
        PendingLiveCopy.worldLoaded(true);
        assertEquals(Optional.empty(), PendingLiveCopy.takeRehearsal());
        assertTrue(PendingLiveCopy.takeAdvancements(OWNER));
        PendingLiveCopy.set(new PendingLiveCopy.Request(OWNER, "survival").asRehearsal());
        PendingLiveCopy.worldLoaded(false);
        assertEquals(Optional.empty(), PendingLiveCopy.takeRehearsal());
        PendingLiveCopy.worldLoaded(true);
        assertEquals(Optional.empty(), PendingLiveCopy.takeRehearsal());
    }
}
