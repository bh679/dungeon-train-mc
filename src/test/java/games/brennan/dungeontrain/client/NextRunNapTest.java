package games.brennan.dungeontrain.client;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What the crash card says the next run has to be: {@link NextRunNap#label}. */
final class NextRunNapTest {

    private static final String FREE_PLAY = "gui.dungeontrain.custom_content.card.custom.tag";
    private static final String RANKED = "gui.dungeontrain.custom_content.card.default.tag";

    private static List<String> keys(String napSlot, String nextSlot) {
        Component label = NextRunNap.label(napSlot, nextSlot);
        return Stream.concat(Stream.of(label), label.getSiblings().stream())
            .filter(c -> c.getContents() instanceof TranslatableContents)
            .map(c -> ((TranslatableContents) c.getContents()).getKey()).toList();
    }

    @Test
    @DisplayName("A different kind names the kind")
    void kind() {
        assertEquals(List.of(FREE_PLAY), keys("freeplay-normal", "survival-normal"));
        assertEquals(List.of(RANKED), keys("survival-normal", "freeplay-normal"));
    }

    @Test
    @DisplayName("A different difficulty names the difficulty")
    void difficulty() {
        assertEquals(List.of("options.difficulty.hard"), keys("survival-hard", "survival-normal"));
    }

    @Test
    @DisplayName("Both different names both")
    void both() {
        assertEquals(List.of(FREE_PLAY, "options.difficulty.hard"), keys("freeplay-hard", "survival-easy"));
    }

    @Test
    @DisplayName("Test mode names itself, whatever the next run is")
    void testMode() {
        assertEquals(List.of("gui.dungeontrain.perks_test_world"), keys("survival-perktest", "survival-normal"));
    }
}
