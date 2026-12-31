package games.brennan.dungeontrain.portal;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Multiplayer flag of a dimensional room: its default by walls, an author's choice, and where it is stored. */
class PortalRoomLiveTest {

    private static final String BUNDLED_WEIGHTS = "/data/dungeontrain/portals/room/weights.json";

    /** Tags as they were written before the flag existed, one to eighteen segments long. */
    private static final String[] OLD_TAGS = {
        "bedrock", "void", "world_border", "chunk_dimension",
        "endless_repetition/dynamic", "endless_open/dynamic",
        "bedrock/exact/off/off/off/none/sealed/-1",
        "void/exact/off/off/off/none/open/8/42/-1/55",
        "world_border/exact/off/off/off/day/sealed/0/2",
        "bedrock/exact/off/off/off/day/sealed/0/4/0/4/minecraft:blue_concrete/on",
        "endless_repetition/dynamic/off/random:64:10/off/night/repeated/0/0/0/0/minecraft:bedrock/on/on/bottom/two_way/0/on"};

    @Test
    @DisplayName("Parsing is total: anything but on or off is Auto")
    void parse() {
        assertSame(PortalRoomLive.AUTO, PortalRoomLive.parse(null));
        assertSame(PortalRoomLive.AUTO, PortalRoomLive.parse(""));
        assertSame(PortalRoomLive.AUTO, PortalRoomLive.parse("shared"));
        assertSame(PortalRoomLive.AUTO, PortalRoomLive.parse("auto"));
        assertSame(PortalRoomLive.ON, PortalRoomLive.parse(" On "));
        assertSame(PortalRoomLive.OFF, PortalRoomLive.parse("off"));
        assertSame(PortalRoomLive.ON, PortalRoomLive.of(true));
        assertSame(PortalRoomLive.OFF, PortalRoomLive.of(false));
    }

    @Test
    @DisplayName("A room that repeats is off by default, every other room is on")
    void defaultFollowsTheWalls() {
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            PortalRoomSettings s = PortalRoomSettings.DEFAULT.withMode(mode);
            assertSame(PortalRoomLive.AUTO, s.live(), mode.id());
            assertEquals(!mode.tiles(), s.defaultLive(), mode.id());
            assertEquals(!mode.tiles(), s.isLive(), mode.id());
            assertEquals(s.isLive(), PortalLiveRooms.isLive(s), mode.id());
        }
        assertFalse(PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.ENDLESS_REPETITION).isLive());
        assertFalse(PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.ENDLESS_OPEN).isLive());
    }

    @Test
    @DisplayName("A tag from before the flag reads back as its walls' default and is written unchanged")
    void oldTagsUnchanged() {
        for (String tag : OLD_TAGS) {
            PortalRoomSettings settings = PortalRoomSettings.parse(tag);
            assertSame(PortalRoomLive.AUTO, settings.live(), tag);
            assertEquals(!settings.mode().tiles(), settings.isLive(), tag);
            assertEquals(tag, settings.toTag());
            assertEquals(tag, settings.withLive(PortalRoomLive.AUTO).toTag());
        }
    }

    @Test
    @DisplayName("An author's On or Off round trips under every walls mode, as the nineteenth segment")
    void explicitRoundTrips() {
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            for (PortalRoomLive live : new PortalRoomLive[] {PortalRoomLive.ON, PortalRoomLive.OFF}) {
                PortalRoomSettings s = PortalRoomSettings.DEFAULT.withMode(mode).withLive(live);
                String tag = s.toTag();
                String[] parts = tag.split("/", -1);
                assertEquals(19, parts.length, tag);
                assertEquals(live.id(), parts[18], tag);
                PortalRoomSettings back = PortalRoomSettings.parse(tag);
                assertSame(live, back.live(), tag);
                assertEquals(live == PortalRoomLive.ON, back.isLive(), tag);
                assertEquals(tag, back.toTag());
            }
        }
    }

    @Test
    @DisplayName("Old tags take an On or an Off and keep everything else they said")
    void overrideOnOldTags() {
        for (String tag : OLD_TAGS) {
            PortalRoomSettings base = PortalRoomSettings.parse(tag);
            for (PortalRoomLive live : new PortalRoomLive[] {PortalRoomLive.ON, PortalRoomLive.OFF}) {
                PortalRoomSettings back = PortalRoomSettings.parse(base.withLive(live).toTag());
                assertEquals(live == PortalRoomLive.ON, back.isLive(), tag);
                assertEquals(base.marksGraves(), back.marksGraves(), tag);
                // Auto again is the tag the room had before anyone touched the flag.
                assertEquals(tag, back.withLive(PortalRoomLive.AUTO).toTag());
            }
        }
    }

    @Test
    @DisplayName("The editor's button switches the answer and leaves an untouched tag behind when switched back")
    void nextSwitches() {
        for (String tag : OLD_TAGS) {
            PortalRoomSettings base = PortalRoomSettings.parse(tag);
            PortalRoomSettings once = PortalRoomSettings.parse(base.nextLive().toTag());
            assertEquals(!base.isLive(), once.isLive(), tag);
            assertSame(PortalRoomLive.of(!base.isLive()), once.live(), tag);
            PortalRoomSettings twice = once.nextLive();
            assertSame(PortalRoomLive.AUTO, twice.live(), tag);
            assertEquals(tag, twice.toTag());
        }
        // From an author's choice that matches the walls, the button still switches.
        PortalRoomSettings on = PortalRoomSettings.DEFAULT.withLive(PortalRoomLive.ON);
        assertSame(PortalRoomLive.OFF, on.nextLive().live());
    }

    @Test
    @DisplayName("An author's choice holds when the walls change, and every other setting change keeps it")
    void choiceHolds() {
        PortalRoomSettings off = PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.VOID).withLive(PortalRoomLive.OFF);
        PortalRoomSettings on = PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.ENDLESS_OPEN).withLive(PortalRoomLive.ON);
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            assertFalse(PortalRoomSettings.parse(off.withMode(mode).toTag()).isLive(), mode.id());
            assertTrue(PortalRoomSettings.parse(on.withMode(mode).toTag()).isLive(), mode.id());
        }
        assertFalse(off.nextFog().isLive());
        assertFalse(off.withDrift(PortalRoomDrift.OFF).isLive());
        assertFalse(off.withEntrance(PortalRoomEntrance.ONE_WAY).isLive());
        assertFalse(off.withLockBlock("minecraft:stone").isLive());
        assertFalse(off.withBooks(PortalRoomBooks.DEFAULT).withContents(PortalRoomContents.OFF).isLive());
        assertFalse(off.withDoorOffset(new PortalRoomDoorOffset(1)).withExitDoorOffset(new PortalRoomDoorOffset(-1)).isLive());
    }

    @Test
    @DisplayName("A graveyard keeps its gravestones segment in front of an author's choice")
    void gravesInFront() {
        PortalRoomSettings graves = new PortalRoomSettings(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.DYNAMIC)
            .withGraves(PortalRoomGraves.ON);
        assertFalse(graves.isLive());
        assertEquals(18, graves.toTag().split("/").length);
        PortalRoomSettings shared = PortalRoomSettings.parse(graves.withLive(PortalRoomLive.ON).toTag());
        assertTrue(shared.marksGraves());
        assertTrue(shared.isLive());
        assertEquals(19, shared.toTag().split("/").length);
    }

    @Test
    @DisplayName("Every bundled room follows its walls: no bundled tag carries a choice")
    void bundledRoomsFollowTheirWalls() throws IOException {
        JsonObject rooms;
        try (Reader reader = new InputStreamReader(
                PortalRoomLiveTest.class.getResourceAsStream(BUNDLED_WEIGHTS), StandardCharsets.UTF_8)) {
            rooms = JsonParser.parseReader(reader).getAsJsonObject();
        }
        int checked = 0;
        for (Map.Entry<String, JsonElement> room : rooms.entrySet()) {
            if (!room.getValue().isJsonObject() || !room.getValue().getAsJsonObject().has("mode")) continue;
            String tag = room.getValue().getAsJsonObject().get("mode").getAsString();
            PortalRoomSettings settings = PortalRoomSettings.parse(tag);
            assertSame(PortalRoomLive.AUTO, settings.live(), room.getKey());
            assertEquals(!settings.mode().tiles(), settings.isLive(), room.getKey());
            assertTrue(settings.toTag().split("/", -1).length < 19, room.getKey());
            checked++;
        }
        assertTrue(checked > 100, "read " + checked + " bundled rooms");
        assertFalse(rooms.has("meeting"), "the old design's room is gone");
    }

    @Test
    @DisplayName("The longest tag a room can write fits the editor status packet")
    void longestTagFits() {
        PortalRoomSettings s = PortalRoomSettings.DEFAULT.withLive(PortalRoomLive.OFF)
            .withDoorOffset(new PortalRoomDoorOffset(-PortalRoomLayout.MAX_WIDTH))
            .withDoorHeightOffset(new PortalRoomDoorHeightOffset(PortalRoomLayout.MAX_HEIGHT))
            .withExitDoorOffset(new PortalRoomDoorOffset(PortalRoomLayout.MAX_WIDTH - 1))
            .withExitDoorHeightOffset(new PortalRoomDoorHeightOffset(PortalRoomLayout.MAX_HEIGHT - 1))
            .withLockBlock("x".repeat(PortalRoomLock.BLOCK_ID_MAX))
            .withFog(PortalRoomFog.OFF).withDrift(PortalRoomDrift.OFF).withEntrance(PortalRoomEntrance.ONE_WAY);
        for (PortalRoomBooks.Kind kind : PortalRoomBooks.Kind.values()) {
            String tag = s.withBooks(new PortalRoomBooks(kind, PortalRoomBooks.MAX_WEIGHT, PortalRoomBooks.MAX_WEIGHT,
                PortalRoomBooks.MAX_WEIGHT, PortalRoomBooks.MAX_BOOK_BOUND, PortalRoomBooks.MAX_BOOK_BOUND)).toTag();
            assertTrue(tag.endsWith("/off"), tag);
            assertTrue(tag.length() <= games.brennan.dungeontrain.net.EditorStatusPacket.MODE_TAG_MAX, tag);
        }
    }
}
