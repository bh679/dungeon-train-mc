package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A chest's Luck bonus goes in after its own Live Eyes were decided, so {@link LuckyLootEvents} has to decide
 * the ones it adds: left undecided, they look real in the chest and turn into TVs in the player's hand.
 */
final class LuckyLiveEyeOrderTest {

    private static final String SOURCE = "src/main/java/games/brennan/dungeontrain/event/LuckyLootEvents.java";

    @Test
    @DisplayName("Live Eyes a chest's Luck bonus adds are decided right after they are placed")
    void bonusLiveEyesAreDecidedOncePlaced() throws IOException {
        String source = Files.readString(RepoPaths.root().resolve(SOURCE));
        int placed = source.indexOf("placeIntoEmptySlots(container, candidates, wanted, placed)");
        int decided = source.indexOf("LiveEyeContainerEvents.see(player, level, pos)");
        assertTrue(placed >= 0, "LuckyLootEvents no longer places its bonus where this test looks");
        assertTrue(decided > placed, "Live Eyes from the Luck bonus must be decided after they are placed");
    }
}
