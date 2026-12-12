package games.brennan.dungeontrain.client;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CosmicAppleRefusalNoticeTest {

    @Test
    void fullyVisibleUntilTheFade() {
        assertEquals(255, CosmicAppleRefusalNotice.alphaAt(0));
        assertEquals(255, CosmicAppleRefusalNotice.alphaAt(CosmicAppleRefusalNotice.SHOW_MS - CosmicAppleRefusalNotice.FADE_MS));
    }

    @Test
    void fadesOutThenGoes() {
        long mid = CosmicAppleRefusalNotice.SHOW_MS - CosmicAppleRefusalNotice.FADE_MS / 2;
        int half = CosmicAppleRefusalNotice.alphaAt(mid);
        assertTrue(half > 100 && half < 155, "half-way through the fade, got " + half);
        assertEquals(0, CosmicAppleRefusalNotice.alphaAt(CosmicAppleRefusalNotice.SHOW_MS));
        assertEquals(0, CosmicAppleRefusalNotice.alphaAt(-1));
    }

    @Test
    void onlyTheAppleLinesAreMovedOffTheActionBar() {
        assertTrue(CosmicAppleRefusalNotice.isAppleLine(Component.translatable("message.dungeontrain.cosmic_apple.ender_chest.2")));
        assertFalse(CosmicAppleRefusalNotice.isAppleLine(Component.translatable("container.enderchest")));
        assertFalse(CosmicAppleRefusalNotice.isAppleLine(Component.literal("The apple refuses entry")));
    }
}
