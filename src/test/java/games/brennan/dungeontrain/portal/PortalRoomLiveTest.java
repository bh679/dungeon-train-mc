package games.brennan.dungeontrain.portal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Live setting of a dimensional room: where it is stored and which rooms it means anything for. */
class PortalRoomLiveTest {

    /** The tag the bundled live room ships with. */
    private static final String MEETING =
        "bedrock/exact/off/off/off/none/sealed/0/0/0/0/minecraft:bedrock/auto/off/bottom/two_way/0/off/on";

    @Test
    @DisplayName("Parsing is total, and the setting steps Off, On and back")
    void parseAndNext() {
        assertSame(PortalRoomLive.OFF, PortalRoomLive.parse(null));
        assertSame(PortalRoomLive.OFF, PortalRoomLive.parse(""));
        assertSame(PortalRoomLive.OFF, PortalRoomLive.parse("shared"));
        assertSame(PortalRoomLive.ON, PortalRoomLive.parse(" On "));
        assertSame(PortalRoomLive.ON, PortalRoomLive.OFF.next());
        assertSame(PortalRoomLive.OFF, PortalRoomLive.ON.next());
    }

    @Test
    @DisplayName("A live room keeps the mark through its tag, as the nineteenth segment")
    void tagRoundTrips() {
        PortalRoomSettings live = PortalRoomSettings.parse(MEETING);
        assertTrue(live.isLive());
        assertSame(PortalRoomDrift.OFF, live.drift());
        assertEquals(MEETING, live.toTag());
        assertEquals(19, live.toTag().split("/").length);
        assertEquals(live, PortalRoomSettings.parse(live.toTag()));
    }

    @Test
    @DisplayName("Every other setting change keeps the mark")
    void withersKeepIt() {
        PortalRoomSettings live = PortalRoomSettings.DEFAULT.withLive(PortalRoomLive.ON);
        assertTrue(live.nextFog().isLive());
        assertTrue(live.withDrift(PortalRoomDrift.OFF).isLive());
        assertTrue(live.withEntrance(PortalRoomEntrance.ONE_WAY).isLive());
        assertTrue(live.withLockBlock("minecraft:stone").isLive());
        assertTrue(live.withDoorOffset(new PortalRoomDoorOffset(1)).withExitDoorOffset(new PortalRoomDoorOffset(-1)).isLive());
        assertTrue(live.withBooks(PortalRoomBooks.DEFAULT).withContents(PortalRoomContents.OFF).isLive());
        assertTrue(PortalRoomSettings.parse(live.toTag()).isLive());
        assertEquals(live.toTag(), PortalRoomSettings.parse(live.toTag()).toTag());
        assertFalse(live.nextLive().isLive());
    }

    @Test
    @DisplayName("Rooms that are not live write the tag they always wrote")
    void offWritesNothing() {
        for (String tag : new String[] {"bedrock", "void", "endless_repetition/dynamic",
            "bedrock/exact/off/off/off/none/sealed/-1",
            "bedrock/exact/off/off/off/day/sealed/0/4/0/4/minecraft:blue_concrete/on",
            "endless_repetition/dynamic/off/random:64:10/off/night/repeated/0/0/0/0/minecraft:bedrock/on/on/bottom/two_way/0/on"}) {
            PortalRoomSettings settings = PortalRoomSettings.parse(tag);
            assertFalse(settings.isLive(), tag);
            assertEquals(tag, settings.toTag());
            assertEquals(tag, settings.withLive(PortalRoomLive.OFF).toTag());
        }
    }

    @Test
    @DisplayName("Only a Bedrock room is live, whatever it was last set to")
    void onlyBedrock() {
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            PortalRoomSettings s = PortalRoomSettings.DEFAULT.withLive(PortalRoomLive.ON).withMode(mode);
            assertEquals(mode == PortalRoomMode.BEDROCK, s.isLive(), mode.id());
            assertEquals(s.isLive(), s.toTag().split("/").length == 19, mode.id());
            // The mark is kept under the other walls, so switching back brings it back.
            assertTrue(s.withMode(PortalRoomMode.BEDROCK).isLive(), mode.id());
        }
    }

    @Test
    @DisplayName("A graveyard's tag is unchanged by the new segment after it")
    void gravesStillLast() {
        PortalRoomSettings graves = new PortalRoomSettings(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.DYNAMIC)
            .withGraves(PortalRoomGraves.ON).withLive(PortalRoomLive.ON);
        assertTrue(graves.marksGraves());
        assertFalse(graves.isLive());
        assertEquals(18, graves.toTag().split("/").length);
    }

    @Test
    @DisplayName("The longest tag a live room can write fits the editor status packet")
    void longestTagFits() {
        PortalRoomSettings s = PortalRoomSettings.DEFAULT.withLive(PortalRoomLive.ON)
            .withDoorOffset(new PortalRoomDoorOffset(-PortalRoomLayout.MAX_WIDTH))
            .withDoorHeightOffset(new PortalRoomDoorHeightOffset(PortalRoomLayout.MAX_HEIGHT))
            .withExitDoorOffset(new PortalRoomDoorOffset(PortalRoomLayout.MAX_WIDTH - 1))
            .withExitDoorHeightOffset(new PortalRoomDoorHeightOffset(PortalRoomLayout.MAX_HEIGHT - 1))
            .withLockBlock("x".repeat(PortalRoomLock.BLOCK_ID_MAX))
            .withFog(PortalRoomFog.OFF).withDrift(PortalRoomDrift.OFF).withEntrance(PortalRoomEntrance.ONE_WAY);
        for (PortalRoomBooks.Kind kind : PortalRoomBooks.Kind.values()) {
            String tag = s.withBooks(new PortalRoomBooks(kind, PortalRoomBooks.MAX_WEIGHT, PortalRoomBooks.MAX_WEIGHT,
                PortalRoomBooks.MAX_WEIGHT, PortalRoomBooks.MAX_BOOK_BOUND, PortalRoomBooks.MAX_BOOK_BOUND)).toTag();
            assertTrue(tag.endsWith("/on"), tag);
            assertTrue(tag.length() <= games.brennan.dungeontrain.net.EditorStatusPacket.MODE_TAG_MAX, tag);
        }
    }
}
