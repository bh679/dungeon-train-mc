package games.brennan.dungeontrain.cheat;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Only the line the world already shows is left out of the list; every other recorded reason stays. */
final class RunIntegrityCustomContentCauseTest {

    @Test
    void onlyTheCustomContentLineMatches() {
        assertTrue(RunIntegrity.isCustomContentCause(
            Component.translatable("chat.dungeontrain.free_play.cause.custom_content")));
        assertFalse(RunIntegrity.isCustomContentCause(
            Component.translatable("chat.dungeontrain.free_play.cause.command", "/give")));
        assertFalse(RunIntegrity.isCustomContentCause(Component.literal("something else")));
    }
}
