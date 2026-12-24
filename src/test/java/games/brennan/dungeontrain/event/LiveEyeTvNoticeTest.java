package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.event.LiveEyeTvNotice.Where;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which line explains a Live Eye that became a TV. */
final class LiveEyeTvNoticeTest {

    @Test
    @DisplayName("names the first place the player's own Live Eye is found")
    void namesThePlace() {
        assertEquals(Where.WORN, LiveEyeTvNotice.where(true, 1, 1, 1));
        assertEquals(Where.INVENTORY, LiveEyeTvNotice.where(false, 1, 1, 1));
        assertEquals(Where.ENDER_CHEST, LiveEyeTvNotice.where(false, 0, 1, 1));
        assertEquals(Where.BACKPACK, LiveEyeTvNotice.where(false, 0, 0, 1));
        assertEquals(Where.NOWHERE, LiveEyeTvNotice.where(false, 0, 0, 0));
    }

    @Test
    @DisplayName("every place has its own line, and having none sorts last so a real place wins")
    void linesAndOrder() {
        assertEquals(List.of("tv_worn", "tv_inventory", "tv_ender_chest", "tv_backpack", "tv_not_now"),
            Arrays.stream(Where.values()).map(w -> w.key.substring("chat.dungeontrain.live.".length())).toList());
    }
}
