package games.brennan.dungeontrain.narrative;

import games.brennan.dungeontrain.narrative.PerkWelcomeBook.Delivery;
import games.brennan.dungeontrain.narrative.PerkWelcomeBook.Progress;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When the perk book is delivered ({@link PerkWelcomeBook}), and the progress behind it. */
final class PerkWelcomeBookTest {

    private static final RandomBookFile QUESTIONS = book("questions");
    private static final RandomBookFile JOURNEY = book("journey");
    private static final RandomBookFile PERK = book("who_will_you_be");

    private static RandomBookFile book(String name) {
        return new RandomBookFile(ResourceLocation.fromNamespaceAndPath("dungeontrain", name), name,
            "Brennan Hatton", 0, 1, List.of("text"));
    }

    private static Set<String> picks(List<RandomBookFile> perkBooks, Set<String> read) {
        Set<String> out = new HashSet<>();
        for (long seed = 0; seed < 500; seed++) {
            out.add(StartingBookFactory.pickWelcome(List.of(JOURNEY, QUESTIONS), perkBooks,
                b -> b == JOURNEY ? 2 : 1, read, seed * 7919L).orElseThrow().basename());
        }
        return out;
    }

    @Test
    @DisplayName("never without perks, or before a perk is unlocked")
    void neverWithoutPerks() {
        assertEquals(Delivery.NEVER, PerkWelcomeBook.delivery(false, true, Progress.NONE));
        assertEquals(Delivery.NEVER, PerkWelcomeBook.delivery(true, false, Progress.NONE));
        assertEquals(Delivery.NEVER, PerkWelcomeBook.delivery(false, true, Progress.NONE.withRead()));
    }

    @Test
    @DisplayName("every life until read or ten apples, whichever comes first")
    void alwaysUntilReadOrTenApples() {
        assertEquals(Delivery.ALWAYS, PerkWelcomeBook.delivery(true, true, Progress.NONE));
        assertEquals(Delivery.ALWAYS, PerkWelcomeBook.delivery(true, true, Progress.NONE.withApples(9)));
        assertEquals(Delivery.RANDOM, PerkWelcomeBook.delivery(true, true, Progress.NONE.withApples(10)));
        assertEquals(Delivery.RANDOM, PerkWelcomeBook.delivery(true, true, Progress.NONE.withRead()));
    }

    @Test
    @DisplayName("apples add up, stop at ten, and bad numbers do nothing")
    void applesAddUp() {
        assertEquals(7, Progress.NONE.withApples(3).withApples(4).applesEaten());
        assertEquals(10, Progress.NONE.withApples(8).withApples(Integer.MAX_VALUE).applesEaten());
        assertEquals(0, Progress.NONE.withApples(-5).applesEaten());
        assertEquals(0, new Progress(false, -3).applesEaten());
    }

    @Test
    @DisplayName("in the random pool it waits for the tiers, then comes up among the read books")
    void randomPool() {
        assertEquals(Set.of("questions"), picks(List.of(PERK), Set.of()));
        assertEquals(Set.of("journey"), picks(List.of(PERK), Set.of("questions")));
        assertEquals(Set.of("questions", "journey", "who_will_you_be"),
            picks(List.of(PERK), Set.of("questions", "journey")));
        assertEquals(Set.of("questions", "journey"), picks(List.of(), Set.of("questions", "journey")));
    }

    @Test
    @DisplayName("progress survives a save, with real play and test worlds apart")
    void savedApart() {
        PlayerPlayedMarker.State state = new PlayerPlayedMarker.State();
        state.newWorldCount = 4;
        state.setPerkBook(false, Progress.NONE.withApples(6));
        state.setPerkBook(true, Progress.NONE.withRead());

        PlayerPlayedMarker.State loaded = PlayerPlayedMarker.fromProperties(PlayerPlayedMarker.toProperties(state));
        assertEquals(new Progress(false, 6), loaded.perkBook(false));
        assertEquals(new Progress(true, 0), loaded.perkBook(true));
        assertEquals(4, loaded.newWorldCount);
    }

    @Test
    @DisplayName("a player with no progress has no mention of it in their file")
    void noProgressLeavesNoTrace() {
        Properties props = PlayerPlayedMarker.toProperties(new PlayerPlayedMarker.State());
        assertFalse(props.stringPropertyNames().stream().anyMatch(k -> k.startsWith("perk_")));
        assertEquals(Progress.NONE, PlayerPlayedMarker.fromProperties(new Properties()).perkBook(false));
        assertTrue(props.containsKey("new_world_count"));
    }
}
