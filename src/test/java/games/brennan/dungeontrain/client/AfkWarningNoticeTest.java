package games.brennan.dungeontrain.client;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AfkWarningNoticeTest {

    @Test
    @DisplayName("both away warnings are picked out by key, other chat is not")
    void picksOutWarnings() {
        assertTrue(AfkWarningNotice.isWarning(Component.translatable("chat.dungeontrain.afk.warning")));
        assertTrue(AfkWarningNotice.isWarning(Component.translatable("chat.dungeontrain.afk.warning.host")));
        assertFalse(AfkWarningNotice.isWarning(Component.translatable("chat.dungeontrain.afk_rewind")));
        assertFalse(AfkWarningNotice.isWarning(
            Component.literal("You have been away for 4 minutes. Move or press a key within 1 minute to stay connected.")));
    }
}
