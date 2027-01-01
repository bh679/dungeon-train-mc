package games.brennan.dungeontrain.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.client.menu.RelayReach.Reason;
import games.brennan.dungeontrain.client.menu.RelayReach.State;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NewWorldLookTest {

    @Test
    void connectedFreshRunIsGreenNewWorld() {
        NewWorldLook look = NewWorldLook.of(false, State.ONLINE, Reason.NONE);
        assertEquals(NewWorldLook.NEW_WORLD_KEY, look.labelKey());
        assertTrue(look.g() > look.r() && look.g() > look.b(), "green");
        assertNull(look.tooltipKey());
    }

    @Test
    void connectedNapKeepsTheBlueReboard() {
        NewWorldLook look = NewWorldLook.of(true, State.ONLINE, Reason.NONE);
        assertEquals(NewWorldLook.REBOARD_KEY, look.labelKey());
        assertEquals(0.35F, look.r());
        assertEquals(0.6F, look.g());
        assertEquals(1.0F, look.b());
    }

    @Test
    void notConnectedFreshRunIsPlainPlayOffline() {
        NewWorldLook look = NewWorldLook.of(false, State.OFFLINE, Reason.SERVER);
        assertEquals(NewWorldLook.OFFLINE_KEY, look.labelKey());
        assertEquals(1.0F, look.r());
        assertEquals(1.0F, look.g());
        assertEquals(1.0F, look.b());
        assertEquals("gui.dungeontrain.new_world.reason.server", look.tooltipKey());
    }

    @Test
    void notConnectedNapIsAGreyerBlueReboardOffline() {
        NewWorldLook online = NewWorldLook.of(true, State.ONLINE, Reason.NONE);
        NewWorldLook look = NewWorldLook.of(true, State.OFFLINE, Reason.NO_INTERNET);
        assertEquals(NewWorldLook.REBOARD_OFFLINE_KEY, look.labelKey());
        assertTrue(look.b() > look.g() && look.g() > look.r(), "still blue");
        assertTrue(look.b() - look.r() < online.b() - online.r(), "greyer than the connected blue");
    }

    @Test
    void checkingKeepsTodaysLookAndSaysConnecting() {
        NewWorldLook fresh = NewWorldLook.of(false, State.CHECKING, Reason.CONNECTING);
        assertEquals(NewWorldLook.NEW_WORLD_KEY, fresh.labelKey());
        assertEquals(1.0F, fresh.g());
        assertEquals(1.0F, fresh.r());
        assertEquals("gui.dungeontrain.new_world.reason.connecting", fresh.tooltipKey());
        assertEquals(NewWorldLook.REBOARD_KEY, NewWorldLook.of(true, State.CHECKING, Reason.CONNECTING).labelKey());
    }

    @Test
    void internetOffReadsAsOfflineWithItsOwnReason() {
        NewWorldLook look = NewWorldLook.of(false, State.INTERNET_OFF, Reason.INTERNET_OFF);
        assertEquals(NewWorldLook.OFFLINE_KEY, look.labelKey());
        assertEquals("gui.dungeontrain.new_world.reason.internet_off", look.tooltipKey());
        assertEquals(NewWorldLook.REBOARD_OFFLINE_KEY,
                NewWorldLook.of(true, State.INTERNET_OFF, Reason.INTERNET_OFF).labelKey());
    }

    @Test
    void aRunFromAnotherComputerSaysSoOnReboardWithItsDate() {
        NewWorldLook look = NewWorldLook.of(true, State.ONLINE, Reason.NONE, 1_766_534_400_000L);
        assertEquals(NewWorldLook.REBOARD_KEY, look.labelKey());
        assertEquals(NewWorldLook.ARRIVED_KEY, look.tooltipKey());
        assertEquals(1_766_534_400_000L, look.tooltipDateMs());
        assertNotEquals(look, NewWorldLook.of(true, State.ONLINE, Reason.NONE, 1_766_620_800_000L), "another day is another look");
    }

    @Test
    void aRunSavedHereSaysNothing() {
        NewWorldLook look = NewWorldLook.of(true, State.ONLINE, Reason.NONE, 0L);
        assertNull(look.tooltipKey());
        assertEquals(look, NewWorldLook.of(true, State.ONLINE, Reason.NONE));
    }

    @Test
    void notBeingConnectedIsExplainedFirst() {
        NewWorldLook look = NewWorldLook.of(true, State.OFFLINE, Reason.NO_INTERNET, 1_766_534_400_000L);
        assertEquals(NewWorldLook.REBOARD_OFFLINE_KEY, look.labelKey());
        assertEquals("gui.dungeontrain.new_world.reason.no_internet", look.tooltipKey());
        assertEquals(0L, look.tooltipDateMs());
    }

    @Test
    void newWorldNeverCarriesTheArrivedLine() {
        assertNull(NewWorldLook.of(false, State.ONLINE, Reason.NONE, 1_766_534_400_000L).tooltipKey());
    }

    @Test
    void theArrivedLineIsInTheLangFileWithOneArgument() throws IOException {
        try (InputStream in = NewWorldLookTest.class.getResourceAsStream("/assets/dungeontrain/lang/en_us.json")) {
            assertNotNull(in);
            JsonObject lang = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("%s run from another computer", lang.get(NewWorldLook.ARRIVED_KEY).getAsString());
        }
    }

    @Test
    void aReasonChangeIsADifferentLook() {
        assertNotEquals(NewWorldLook.of(false, State.OFFLINE, Reason.SERVER),
                NewWorldLook.of(false, State.OFFLINE, Reason.RECONNECTING));
    }

    /** Every reason the button can show has English text, with no long dashes. */
    @Test
    void everyReasonAndLabelHasText() throws IOException {
        JsonObject lang;
        try (InputStream in = NewWorldLookTest.class.getResourceAsStream("/assets/dungeontrain/lang/en_us.json")) {
            assertNotNull(in, "en_us.json on the test classpath");
            lang = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
        for (Reason reason : Reason.values()) {
            String key = NewWorldLook.tooltipKey(reason);
            if (key == null) continue;
            assertTrue(lang.has(key), key);
            assertTrue(!lang.get(key).getAsString().contains("\u2014"), key);
        }
        for (String key : new String[] {NewWorldLook.NEW_WORLD_KEY, NewWorldLook.REBOARD_KEY,
                NewWorldLook.OFFLINE_KEY, NewWorldLook.REBOARD_OFFLINE_KEY}) {
            assertTrue(lang.has(key), key);
        }
    }

    @Test
    void aRunInAFriendsWorldNamesThemEvenOffline() {
        NewWorldLook look = NewWorldLook.of(true, State.OFFLINE, Reason.NONE)
            .inFriendsWorld(new NextRunNap.Friend("Sam", 5L));
        assertEquals(NewWorldLook.REBOARD_KEY, look.labelKey());
        assertEquals(NewWorldLook.FRIEND_KEY, look.tooltipKey());
        assertEquals("Sam", look.friendName());
        assertEquals(5L, look.tooltipDateMs());
    }
}
