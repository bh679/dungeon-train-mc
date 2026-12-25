package games.brennan.dungeontrain.nap;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.nap.NapService.afkRefusal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AfkBedSaveTest {

    @Test
    @DisplayName("an AFK bed save keeps every rule a bed has")
    void refusals() {
        assertNull(afkRefusal(true, true, () -> true, () -> false, () -> false, () -> false));
        assertEquals("not a generated run world", afkRefusal(false, true, () -> true, () -> false, () -> false, () -> false));
        assertEquals("the run does not allow a nap", afkRefusal(true, false, () -> true, () -> false, () -> false, () -> false));
        assertEquals("not on the train", afkRefusal(true, true, () -> false, () -> false, () -> false, () -> false));
        assertEquals("hostile mobs nearby", afkRefusal(true, true, () -> true, () -> true, () -> false, () -> false));
        assertEquals("another player is saved in this world",
            afkRefusal(true, true, () -> true, () -> false, () -> true, () -> false));
        assertEquals("another player is connecting",
            afkRefusal(true, true, () -> true, () -> false, () -> false, () -> true));
    }
}
