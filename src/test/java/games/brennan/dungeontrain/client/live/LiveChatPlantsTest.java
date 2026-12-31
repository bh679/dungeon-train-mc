package games.brennan.dungeontrain.client.live;

import com.google.gson.JsonParser;
import games.brennan.dungeontrain.chat.ChatSpawn;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class LiveChatPlantsTest {

    private static String key(String body) {
        Component said = LiveChatPlants.said(JsonParser.parseString(body).getAsJsonObject(), ChatSpawn.ROSE);
        return said == null ? "" : ((TranslatableContents) said.getContents()).getKey().replace("chat.dungeontrain.live_plant.", "");
    }

    @Test
    @DisplayName("each of the relay's answers has its own words, an unknown one none")
    void answers() {
        assertEquals("plant", key("{\"plant\":{\"kind\":\"sent\"}}"));
        assertEquals("wait", key("{\"plant\":{\"kind\":\"wait\"}}"));
        assertEquals("wait_own", key("{\"plant\":{\"kind\":\"wait\",\"own\":true}}"));
        assertEquals("snowman", key("{\"plant\":{\"kind\":\"snowman\",\"waitMs\":5000}}"));
        assertEquals("full", key("{\"plant\":{\"kind\":\"full\"}}"));
        for (String body : new String[] {"{}", "{\"plant\":3}", "{\"plant\":{\"kind\":\"later\"}}"}) assertEquals("", key(body));
    }

    @Test
    @DisplayName("a change is reported soon, no change every half minute")
    void reports() {
        assertFalse(LiveChatPlants.reportDue(true, 1_999));
        assertTrue(LiveChatPlants.reportDue(true, 2_000));
        assertFalse(LiveChatPlants.reportDue(false, 29_999));
        assertTrue(LiveChatPlants.reportDue(false, 30_000));
    }
}
