package games.brennan.dungeontrain.advancement;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link SurveyAdvancement}: The Great Beyond is earned only by a survey answered after death. */
final class SurveyAdvancementTest {

    @Test
    @DisplayName("survey completed while alive (/bug, /feedback): not granted")
    void aliveCompletionDoesNotGrant() {
        assertFalse(SurveyAdvancement.shouldGrant(false));
    }

    @Test
    @DisplayName("survey completed after death (death screen, tribute room): granted")
    void afterDeathCompletionGrants() {
        assertTrue(SurveyAdvancement.shouldGrant(true));
    }
}
