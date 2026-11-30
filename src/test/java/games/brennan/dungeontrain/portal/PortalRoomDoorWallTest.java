package games.brennan.dungeontrain.portal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Door Wall setting: whether the copies standing against the portal carriages carry their own end
 * wall through the corridor mouth's plane.
 *
 * <p>The property that matters most here is the <b>default</b>: {@link PortalRoomDoorWall#REPEATED}
 * since 2026-09-05, so every tag with no seventh segment — and every tag that names the setting
 * badly — tiles the room exactly as its author built it. Merged is the opt-in.</p>
 */
class PortalRoomDoorWallTest {

    @Test
    @DisplayName("An absent, blank or unreadable segment is Kept — the default — and Merged must be named")
    void parseIsTotalAndDefaultsToKept() {
        assertEquals(PortalRoomDoorWall.REPEATED, PortalRoomDoorWall.DEFAULT);
        assertEquals(PortalRoomDoorWall.REPEATED, PortalRoomDoorWall.parse(null));
        assertEquals(PortalRoomDoorWall.REPEATED, PortalRoomDoorWall.parse(""));
        assertEquals(PortalRoomDoorWall.REPEATED, PortalRoomDoorWall.parse("   "));
        assertEquals(PortalRoomDoorWall.REPEATED, PortalRoomDoorWall.parse("seeled"));
        assertEquals(PortalRoomDoorWall.REPEATED, PortalRoomDoorWall.parse("on"));
        assertEquals(PortalRoomDoorWall.SEALED, PortalRoomDoorWall.parse("SEALED"));
        assertEquals(PortalRoomDoorWall.SEALED, PortalRoomDoorWall.parse(" sealed "));
        assertEquals(PortalRoomDoorWall.REPEATED, PortalRoomDoorWall.parse(" repeated "));
    }

    @Test
    @DisplayName("repeats() is the one question the block writes ask")
    void repeatsNamesTheBehaviour() {
        assertFalse(PortalRoomDoorWall.SEALED.repeats());
        assertTrue(PortalRoomDoorWall.REPEATED.repeats());
    }

    @Test
    @DisplayName("The button cycles both ways round")
    void nextWraps() {
        assertEquals(PortalRoomDoorWall.REPEATED, PortalRoomDoorWall.SEALED.next());
        assertEquals(PortalRoomDoorWall.SEALED, PortalRoomDoorWall.REPEATED.next());
    }

    @Test
    @DisplayName("Endless Repetition, Endless Open, Void and World Border use it; every other mode reads back Sealed")
    void appliesOnlyWhereATileHasAWall() {
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            PortalRoomSettings settings = new PortalRoomSettings(mode, PortalRoomCopies.DYNAMIC,
                PortalRoomContents.DEFAULT, null, PortalRoomBooks.DEFAULT, PortalRoomSky.NONE,
                PortalRoomDoorWall.REPEATED);
            if (mode == PortalRoomMode.ENDLESS_REPETITION) {
                assertTrue(settings.doorWallApplies(), mode.id() + " applies");
                assertEquals(PortalRoomDoorWall.REPEATED, settings.effectiveDoorWall(), mode.id());
                continue;
            }
            if (mode.opensDoorWall()) {
                // Void, World Border and Endless Open offer Filled / Open; a stored Kept reads as Filled.
                assertTrue(settings.doorWallApplies(), mode.id() + " applies");
                assertEquals(PortalRoomDoorWall.SEALED, settings.effectiveDoorWall(), mode.id());
                continue;
            }
            // Endless Open writes no walls, and the two sealed modes append no tiles at all — a copy
            // handed that plane there has nothing to fill it with, which is a hole in the one
            // boundary that may not have one. Pinned to SEALED by name: it is no longer the default,
            // and Endless Open's faces are only opened because its walls do not "repeat".
            assertFalse(settings.doorWallApplies(), mode.id() + " does not apply");
            assertEquals(PortalRoomDoorWall.SEALED, settings.effectiveDoorWall(), mode.id());
            assertFalse(settings.effectiveDoorWall().repeats(), mode.id() + " must not repeat");
        }
    }

    @Test
    @DisplayName("The value survives a change of Sky, Copies or Contents")
    void withersCarryItThrough() {
        PortalRoomSettings repeated = new PortalRoomSettings(PortalRoomMode.ENDLESS_REPETITION,
            PortalRoomCopies.EXACT, PortalRoomContents.DEFAULT, null, PortalRoomBooks.DEFAULT,
            PortalRoomSky.NONE, PortalRoomDoorWall.REPEATED);
        assertEquals(PortalRoomDoorWall.REPEATED, repeated.withSky(PortalRoomSky.DAY).doorWall());
        assertEquals(PortalRoomDoorWall.REPEATED, repeated.nextCopies().doorWall());
        assertEquals(PortalRoomDoorWall.REPEATED,
            repeated.withContents(PortalRoomContents.DEFAULT).doorWall());
    }

    @Test
    @DisplayName("Open is offered only on Void and World Border, where it leaves the corridor mouths unwalled")
    void openOnlyWhereTheRoomStandsInAVoid() {
        assertEquals(PortalRoomDoorWall.OPEN, PortalRoomDoorWall.parse(" open "));
        assertFalse(PortalRoomDoorWall.OPEN.repeats());
        assertEquals(PortalRoomDoorWall.SEALED, PortalRoomDoorWall.OPEN.next(), "endless cycle skips Open");
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            PortalRoomSettings settings = new PortalRoomSettings(mode, PortalRoomCopies.DYNAMIC,
                PortalRoomContents.DEFAULT, null, PortalRoomBooks.DEFAULT, PortalRoomSky.NONE,
                PortalRoomDoorWall.OPEN);
            PortalRoomDoorWall expected = mode.opensDoorWall() ? PortalRoomDoorWall.OPEN
                : mode.tilesWholeRoom() ? PortalRoomDoorWall.REPEATED : PortalRoomDoorWall.SEALED;
            assertEquals(expected, settings.effectiveDoorWall(), mode.id());
        }
        assertTrue(PortalRoomMode.VOID.opensDoorWall());
        assertTrue(PortalRoomMode.WORLD_BORDER.opensDoorWall());
        assertTrue(PortalRoomMode.ENDLESS_OPEN.opensDoorWall());
        assertFalse(PortalRoomMode.CHUNK_VOID.opensDoorWall());
    }

    @Test
    @DisplayName("A Void room cycles Filled and Open, writes only Open, and old void tags stay Filled")
    void voidCyclesFilledAndOpen() {
        PortalRoomSettings filled = PortalRoomSettings.parse("void");
        assertEquals(PortalRoomDoorWall.SEALED, filled.effectiveDoorWall());
        assertEquals("void", filled.toTag());

        PortalRoomSettings open = filled.nextDoorWall();
        assertEquals(PortalRoomDoorWall.OPEN, open.effectiveDoorWall());
        String tag = open.toTag();
        assertTrue(tag.startsWith("void/") && tag.endsWith("/open"), tag);
        assertEquals(PortalRoomDoorWall.OPEN, PortalRoomSettings.parse(tag).effectiveDoorWall());
        assertEquals(tag, PortalRoomSettings.parse(tag).toTag());

        assertEquals(PortalRoomDoorWall.SEALED, open.nextDoorWall().effectiveDoorWall());
        assertEquals("void", open.nextDoorWall().toTag());

        // A long tag that already carries Filled keeps it, and so does a later segment's change.
        String longTag = "void/exact/off/off/off/day/sealed/0/5";
        assertEquals(longTag, PortalRoomSettings.parse(longTag).toTag());
        PortalRoomSettings longOpen = PortalRoomSettings.parse(longTag).nextDoorWall();
        assertEquals("void/exact/off/off/off/day/open/0/5", longOpen.toTag());
    }

    @Test
    @DisplayName("Bundled Void and World Border rooms read back Filled unless set to Open, and re-save byte-identical")
    void bundledVoidRoomsUnchanged() throws java.io.IOException {
        java.util.regex.Pattern modeTag =
            java.util.regex.Pattern.compile("\"mode\"\\s*:\\s*\"((?:void|bedrockless|world_border)[^\"]*)\"");
        int seen = 0;
        try (java.util.stream.Stream<java.nio.file.Path> files =
                 java.nio.file.Files.walk(games.brennan.dungeontrain.RepoPaths.resources())) {
            for (java.nio.file.Path file : (Iterable<java.nio.file.Path>) files
                    .filter(f -> f.toString().endsWith(".json"))::iterator) {
                java.util.regex.Matcher m = modeTag.matcher(java.nio.file.Files.readString(file));
                while (m.find()) {
                    String tag = m.group(1);
                    PortalRoomSettings parsed = PortalRoomSettings.parse(tag);
                    // Only a room an author has set to Open opens; every other one keeps its fill.
                    PortalRoomDoorWall expected = tag.contains("/open")
                        ? PortalRoomDoorWall.OPEN : PortalRoomDoorWall.SEALED;
                    assertEquals(expected, parsed.effectiveDoorWall(), file + " " + tag);
                    assertEquals(tag, parsed.toTag(), file + " " + tag);
                    seen++;
                }
            }
        }
        assertTrue(seen > 0, "found the bundled void rooms");
    }

    @Test
    @DisplayName("A new room is born Open and keeps it through a change of walls; old rooms stay Filled")
    void newRoomsAreOpen() {
        PortalRoomSettings fresh = PortalRoomSettings.parse(PortalRoomSettings.NEW_ROOM.toTag());
        assertEquals(PortalRoomMode.BEDROCK, fresh.mode());
        assertEquals(PortalRoomDoorWall.SEALED, fresh.effectiveDoorWall(), "bedrock has no Open");
        for (PortalRoomMode mode : new PortalRoomMode[] {
                PortalRoomMode.VOID, PortalRoomMode.WORLD_BORDER, PortalRoomMode.ENDLESS_OPEN}) {
            PortalRoomSettings walls = PortalRoomSettings.parse(fresh.withMode(mode).toTag());
            assertEquals(PortalRoomDoorWall.OPEN, walls.effectiveDoorWall(), mode.id());
        }
        // Endless Repetition reads the mark as its own default, Kept.
        assertEquals(PortalRoomDoorWall.REPEATED, PortalRoomSettings.parse(
            fresh.withMode(PortalRoomMode.ENDLESS_REPETITION).toTag()).effectiveDoorWall());
        // A room with no tag at all, or an old one, is untouched.
        assertEquals(PortalRoomDoorWall.SEALED, PortalRoomSettings.parse(null)
            .withMode(PortalRoomMode.VOID).effectiveDoorWall());
        assertEquals("bedrock", PortalRoomSettings.DEFAULT.toTag());
    }
}
