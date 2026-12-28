package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A room's boundary settings and the seed each of its copies rolls from.
 *
 * <p>The seed rule is the load-bearing one: Dynamic is supposed to make copies differ from one
 * another <b>without</b> making a sliding window into a loot machine, and that only holds if the roll
 * is a pure function of where the copy is.</p>
 */
class PortalRoomSettingsTest {

    private static final CarriageDims DIMS = CarriageDims.DEFAULT;
    private static final BlockPos ORIGIN = new BlockPos(200, -60, -30);

    /** One pair's key — the entry corridor's carriage index. Held still where it is not the subject. */
    private static final int PAIR = 47;

    private static PortalStructure structure(PortalRoomMode mode, PortalRoomCopies copies) {
        return new PortalStructure(ORIGIN, "default", PortalRoomLayout.builtInSize(DIMS),
            new PortalRoomSettings(mode, copies), PortalRoomTiling.base());
    }

    // ---- the stored tag ----

    @Test
    @DisplayName("Door Wall is absent from every tag ever written; repetition rooms read back Kept, the rest Sealed")
    void doorWallDefaultsKeptForEveryLegacyTag() {
        // Kept is the default since 2026-09-05 — a deliberate migration of every shipped endless room
        // — but only where the control applies. Every other mode is pinned to Sealed, and none of
        // these tags may grow a segment on the way back out.
        for (String tag : new String[] {
            "bedrock", "void", "endless_open", "endless_repetition",
            "endless_repetition/dynamic", "endless_repetition/dynamic/fit",
            "endless_repetition/dynamic/fit/random:12",
            // The books segment's canonical form, not the "signature" alias — PortalRoomBooks
            // normalises that on the way in, which is its own business and not this test's subject.
            "endless_repetition/dynamic/fit/random:12/mix:0:0:1",
            "endless_repetition/dynamic/fit/random:12/mix:0:0:1/day",
        }) {
            PortalRoomSettings parsed = PortalRoomSettings.parse(tag);
            assertEquals(PortalRoomDoorWall.REPEATED, parsed.doorWall(), tag);
            assertEquals(parsed.mode().tilesWholeRoom() ? PortalRoomDoorWall.REPEATED : PortalRoomDoorWall.SEALED,
                parsed.effectiveDoorWall(), tag + " effective");
            assertEquals(tag, parsed.toTag(), tag + " round-trips unchanged");
        }
    }

    @Test
    @DisplayName("Merged is the value that now has to be written, and only where the control applies")
    void sealedDoorWallRoundTripsAndNeverLeaksOntoOtherModes() {
        String tag = new PortalRoomSettings(PortalRoomMode.ENDLESS_REPETITION,
            PortalRoomCopies.DYNAMIC, PortalRoomContents.DEFAULT, null, PortalRoomBooks.DEFAULT,
            PortalRoomSky.NONE, PortalRoomDoorWall.SEALED).toTag();
        assertEquals(7, tag.split("/", -1).length, tag);
        assertTrue(tag.endsWith("/sealed"), tag);
        assertEquals(PortalRoomDoorWall.SEALED, PortalRoomSettings.parse(tag).doorWall());
        assertEquals(tag, PortalRoomSettings.parse(tag).toTag());

        // An Endless Open room is effectively Sealed, but that is the mode's doing, not a value to
        // store: writing it would grow "/sealed" onto every such tag on its next save.
        String open = new PortalRoomSettings(PortalRoomMode.ENDLESS_OPEN,
            PortalRoomCopies.DYNAMIC, PortalRoomContents.DEFAULT, null, PortalRoomBooks.DEFAULT,
            PortalRoomSky.NONE, PortalRoomDoorWall.SEALED).toTag();
        assertEquals("endless_open/dynamic", open);
    }

    @Test
    @DisplayName("Repeated is the default, so it is not written — and an explicit one is read then dropped")
    void repeatedDoorWallIsTheUnwrittenDefault() {
        String tag = new PortalRoomSettings(PortalRoomMode.ENDLESS_REPETITION,
            PortalRoomCopies.DYNAMIC, PortalRoomContents.DEFAULT, null, PortalRoomBooks.DEFAULT,
            PortalRoomSky.NONE, PortalRoomDoorWall.REPEATED).toTag();
        assertEquals("endless_repetition/dynamic", tag);
        assertEquals(PortalRoomDoorWall.REPEATED, PortalRoomSettings.parse(tag).doorWall());
        // library_dimension shipped with the segment spelt out while it was the opt-in; it still
        // parses, and the writer folds it away as the redundant default it now is.
        PortalRoomSettings explicit = PortalRoomSettings.parse(
            "endless_repetition/dynamic/off/on/off/none/repeated");
        assertEquals(PortalRoomDoorWall.REPEATED, explicit.doorWall());
        // "on" exits are Endless Repetition's own default too, so the whole tail folds away.
        assertEquals("endless_repetition/dynamic", explicit.toTag());
    }

    @Test
    @DisplayName("The longest tag the setting can produce still fits the packet's cap")
    void longestTagFitsTheModeTagCap() {
        String tag = new PortalRoomSettings(PortalRoomMode.ENDLESS_REPETITION,
            new PortalRoomCopies(PortalRoomCopies.Kind.SINGLE,
                "a".repeat(PortalRoomCopies.BLOCK_ID_MAX)),
            PortalRoomContents.DEFAULT, null, PortalRoomBooks.DEFAULT, PortalRoomSky.END,
            PortalRoomDoorWall.REPEATED, new PortalRoomDoorOffset(-PortalRoomLayout.MAX_WIDTH)).toTag();
        assertTrue(tag.length() <= games.brennan.dungeontrain.net.EditorStatusPacket.MODE_TAG_MAX,
            "tag is " + tag.length() + " chars: " + tag);
    }

    @Test
    @DisplayName("Door Offset is absent from every tag ever written, and reads back centred")
    void doorOffsetDefaultsCentredForEveryLegacyTag() {
        for (String tag : new String[] {
            "bedrock", "void", "endless_open", "endless_repetition",
            "endless_repetition/dynamic", "endless_repetition/dynamic/fit",
            "endless_repetition/dynamic/fit/random:12",
            "endless_repetition/dynamic/fit/random:12/mix:0:0:1",
            "endless_repetition/dynamic/fit/random:12/mix:0:0:1/day",
            "endless_repetition/dynamic/fit/random:12/mix:0:0:1/day/sealed",
        }) {
            assertEquals(PortalRoomDoorOffset.DEFAULT, PortalRoomSettings.parse(tag).doorOffset(), tag);
            assertEquals(tag, PortalRoomSettings.parse(tag).toTag(), tag + " round-trips unchanged");
        }
    }

    @Test
    @DisplayName("A non-centred offset is written as the eighth segment, with the seven in front of it")
    void offCentreDoorOffsetRoundTrips() {
        String tag = new PortalRoomSettings(PortalRoomMode.ENDLESS_REPETITION,
            PortalRoomCopies.DYNAMIC, PortalRoomContents.DEFAULT, null, PortalRoomBooks.DEFAULT,
            PortalRoomSky.NONE, PortalRoomDoorWall.SEALED, new PortalRoomDoorOffset(3)).toTag();
        assertEquals(8, tag.split("/", -1).length, tag);
        assertTrue(tag.endsWith("/3"), tag);
        assertEquals(new PortalRoomDoorOffset(3), PortalRoomSettings.parse(tag).doorOffset());
        assertEquals(tag, PortalRoomSettings.parse(tag).toTag());

        // Negative values round-trip too — the sign is meaningful (which side of centre).
        String negativeTag = PortalRoomSettings.DEFAULT.withDoorOffset(new PortalRoomDoorOffset(-4)).toTag();
        assertEquals(new PortalRoomDoorOffset(-4), PortalRoomSettings.parse(negativeTag).doorOffset());
        assertEquals(negativeTag, PortalRoomSettings.parse(negativeTag).toTag());
    }

    @Test
    @DisplayName("Door Height Offset is absent from every tag ever written, and reads back the floor")
    void doorHeightOffsetDefaultsToFloorForEveryLegacyTag() {
        for (String tag : new String[] {
            "bedrock", "void", "endless_open", "endless_repetition",
            "endless_repetition/dynamic", "endless_repetition/dynamic/fit",
            "endless_repetition/dynamic/fit/random:12",
            "endless_repetition/dynamic/fit/random:12/mix:0:0:1",
            "endless_repetition/dynamic/fit/random:12/mix:0:0:1/day",
            "endless_repetition/dynamic/fit/random:12/mix:0:0:1/day/sealed",
            "endless_repetition/dynamic/fit/random:12/mix:0:0:1/day/sealed/3",
        }) {
            assertEquals(PortalRoomDoorHeightOffset.DEFAULT,
                PortalRoomSettings.parse(tag).doorHeightOffset(), tag);
            assertEquals(tag, PortalRoomSettings.parse(tag).toTag(), tag + " round-trips unchanged");
        }
    }

    @Test
    @DisplayName("A raised door height is written as the ninth segment, with the eight in front of it")
    void raisedDoorHeightOffsetRoundTrips() {
        // Both doors at the same place, which is what nine segments mean — the tenth and eleventh
        // are written only once the two mouths differ. Set through the exit withers as well as the
        // entry ones, because moving one door no longer moves the other; see eachDoorMovesAlone.
        String tag = PortalRoomSettings.DEFAULT
            .withDoorOffset(new PortalRoomDoorOffset(3))
            .withDoorHeightOffset(new PortalRoomDoorHeightOffset(5))
            .withExitDoorOffset(new PortalRoomDoorOffset(3))
            .withExitDoorHeightOffset(new PortalRoomDoorHeightOffset(5))
            .toTag();
        assertEquals(9, tag.split("/", -1).length, tag);
        assertTrue(tag.endsWith("/3/5"), tag);
        assertEquals(new PortalRoomDoorHeightOffset(5), PortalRoomSettings.parse(tag).doorHeightOffset());
        assertEquals(tag, PortalRoomSettings.parse(tag).toTag());

        // withDoorHeightOffset must not disturb the door offset already set alongside it.
        assertEquals(new PortalRoomDoorOffset(3), PortalRoomSettings.parse(tag).doorOffset());
    }

    @Test
    @DisplayName("Every with* method preserves the door offset and height offset it did not set")
    void withMethodsPreserveBothDoorOffsets() {
        PortalRoomSettings base = PortalRoomSettings.DEFAULT
            .withDoorOffset(new PortalRoomDoorOffset(2))
            .withDoorHeightOffset(new PortalRoomDoorHeightOffset(4));

        PortalRoomSettings afterMode = base.withMode(PortalRoomMode.ENDLESS_OPEN);
        assertEquals(new PortalRoomDoorOffset(2), afterMode.doorOffset());
        assertEquals(new PortalRoomDoorHeightOffset(4), afterMode.doorHeightOffset());

        PortalRoomSettings afterSky = base.withSky(PortalRoomSky.DAY);
        assertEquals(new PortalRoomDoorOffset(2), afterSky.doorOffset());
        assertEquals(new PortalRoomDoorHeightOffset(4), afterSky.doorHeightOffset());
    }

    @Test
    @DisplayName("A room that does not repeat stores the bare mode id it always did")
    void nonRepeatingRoomsRoundTripAsBareIds() {
        assertEquals("bedrock",
            new PortalRoomSettings(PortalRoomMode.BEDROCK, PortalRoomCopies.DYNAMIC).toTag());
        assertEquals("void",
            new PortalRoomSettings(PortalRoomMode.VOID, PortalRoomCopies.DYNAMIC).toTag());
    }

    @Test
    @DisplayName("Endless Open keeps a Copies choice now — it appends tiles for the setting to roll")
    void endlessOpenKeepsItsSubMode() {
        // It used to flatten to "endless_open", because Copies was gated on the mode tiling the WHOLE
        // room. An open tile is only the floor and the ceiling, but those cells roll from the variant
        // sidecar like any other, so the choice means something and has to survive the round trip.
        assertEquals("endless_open/dynamic",
            new PortalRoomSettings(PortalRoomMode.ENDLESS_OPEN, PortalRoomCopies.DYNAMIC).toTag());
        assertEquals("endless_open",
            new PortalRoomSettings(PortalRoomMode.ENDLESS_OPEN, PortalRoomCopies.EXACT).toTag());
        assertEquals(PortalRoomCopies.DYNAMIC,
            PortalRoomSettings.parse("endless_open/dynamic").copies());
    }

    @Test
    @DisplayName("The sub-mode is only written when it changes something")
    void subModeOmittedAtItsDefault() {
        assertEquals("endless_repetition",
            new PortalRoomSettings(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.EXACT).toTag());
        assertEquals("endless_repetition/dynamic",
            new PortalRoomSettings(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.DYNAMIC).toTag());
    }

    @Test
    @DisplayName("Every settings triple round-trips through its tag")
    void roundTrip() {
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            for (PortalRoomCopies copies : everyCopiesValue()) {
                for (PortalRoomContents contents : PortalRoomContents.values()) {
                    PortalRoomSettings original = new PortalRoomSettings(mode, copies, contents);
                    PortalRoomSettings back = PortalRoomSettings.parse(original.toTag());
                    assertEquals(mode, back.mode(), original.toTag());
                    // The sub-mode only survives where it means anything; elsewhere it reads as
                    // default. Two ways for it not to mean anything, both of them effectiveCopies':
                    // walls that append no tiles at all, and Single under Endless Repetition, where
                    // a tile is a whole room and one block for it would be a solid cube.
                    assertEquals(original.effectiveCopies(), back.copies(), original.toTag());
                    assertEquals(contents, back.contents(), original.toTag());
                }
            }
        }
    }

    @Test
    @DisplayName("Contents is only written when it changes something")
    void contentsOmittedAtItsDefault() {
        assertEquals("bedrock", PortalRoomSettings.DEFAULT.toTag());
        assertEquals("bedrock/exact/fit",
            PortalRoomSettings.DEFAULT.withContents(PortalRoomContents.FIT).toTag());
        assertEquals("endless_repetition/dynamic/tile",
            new PortalRoomSettings(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.DYNAMIC,
                PortalRoomContents.TILE).toTag());
    }

    @Test
    @DisplayName("Tags written before Contents existed still read, as unfurnished rooms")
    void shorterTagsStillParse() {
        // Every tag any earlier version could have written: one segment, or two.
        assertSame(PortalRoomContents.DEFAULT, PortalRoomSettings.parse("bedrock").contents());
        assertSame(PortalRoomContents.DEFAULT, PortalRoomSettings.parse("endless_open").contents());
        PortalRoomSettings twoPart = PortalRoomSettings.parse("endless_repetition/dynamic");
        assertSame(PortalRoomMode.ENDLESS_REPETITION, twoPart.mode());
        assertEquals(PortalRoomCopies.DYNAMIC, twoPart.copies());
        assertSame(PortalRoomContents.DEFAULT, twoPart.contents());
    }

    @Test
    @DisplayName("A misspelt Contents segment leaves the room unfurnished without losing the rest")
    void contentsParseIsTotal() {
        PortalRoomSettings s = PortalRoomSettings.parse("endless_repetition/dynamic/tyle");
        assertSame(PortalRoomMode.ENDLESS_REPETITION, s.mode());
        assertEquals(PortalRoomCopies.DYNAMIC, s.copies());
        assertSame(PortalRoomContents.DEFAULT, s.contents());
    }

    // ---- fog ----

    @Test
    @DisplayName("Fog is absent from every tag ever written and reads back Auto")
    void fogDefaultsToAutoForEveryLegacyTag() {
        for (String tag : new String[] {"bedrock", "endless_open/dynamic",
                "bedrock/exact/off/off/off/none/sealed/-3/2/-3/2/minecraft:obsidian"}) {
            PortalRoomSettings parsed = PortalRoomSettings.parse(tag);
            assertSame(PortalRoomFog.AUTO, parsed.fog(), tag);
            assertEquals(parsed.mode().fogs(), parsed.fogs(), tag);
            assertEquals(tag, parsed.toTag(), tag);
        }
    }

    @Test
    @DisplayName("On and Off round-trip as a thirteenth segment; Auto is never written")
    void fogOverrideRoundTrips() {
        PortalRoomSettings sealedOn = PortalRoomSettings.parse("bedrock").withFog(PortalRoomFog.ON);
        assertTrue(sealedOn.fogs());
        String tag = sealedOn.toTag();
        assertTrue(tag.endsWith("/on"), tag);
        assertEquals(13, tag.split("/", -1).length, tag);
        // Tag-level round trip rather than record equality: toTag writes every earlier segment at
        // its EFFECTIVE value, so a re-parse pins Door Wall the way parse always has.
        assertSame(PortalRoomFog.ON, PortalRoomSettings.parse(tag).fog());
        assertEquals(tag, PortalRoomSettings.parse(tag).toTag());

        PortalRoomSettings endlessOff =
            PortalRoomSettings.parse("endless_repetition/dynamic").withFog(PortalRoomFog.OFF);
        assertFalse(endlessOff.fogs());
        PortalRoomSettings reread = PortalRoomSettings.parse(endlessOff.toTag());
        assertSame(PortalRoomFog.OFF, reread.fog());
        assertEquals(PortalRoomCopies.DYNAMIC, reread.copies());
        assertEquals(endlessOff.toTag(), reread.toTag());

        assertEquals("bedrock", sealedOn.withFog(PortalRoomFog.AUTO).toTag());
    }

    @Test
    @DisplayName("Every wither carries the fog override through, and withFog leaves the rest alone")
    void withersPreserveFog() {
        PortalRoomSettings on = PortalRoomSettings.parse("endless_open/dynamic").withFog(PortalRoomFog.ON);
        assertSame(PortalRoomFog.ON, on.withMode(PortalRoomMode.BEDROCK).fog());
        assertSame(PortalRoomFog.ON, on.withCopies(PortalRoomCopies.EXACT).fog());
        assertSame(PortalRoomFog.ON, on.withContents(PortalRoomContents.FIT).fog());
        assertSame(PortalRoomFog.ON, on.withSky(PortalRoomSky.DAY).fog());
        assertSame(PortalRoomFog.ON, on.withLock(new PortalRoomLock("minecraft:obsidian")).fog());
        assertSame(PortalRoomFog.ON, on.withDoorOffset(new PortalRoomDoorOffset(2)).fog());
        assertSame(PortalRoomMode.ENDLESS_OPEN, on.withFog(PortalRoomFog.OFF).mode());
        assertEquals(PortalRoomCopies.DYNAMIC, on.withFog(PortalRoomFog.OFF).copies());
    }

    // ---- drift ----

    @Test
    @DisplayName("Drift is absent from every tag ever written and reads back On — a locked room drifts unless told not to")
    void driftDefaultsToOnForEveryLegacyTag() {
        for (String tag : new String[] {"bedrock", "endless_open/dynamic",
                "bedrock/exact/off/off/off/none/sealed/-3/2/-3/2/minecraft:obsidian",
                "bedrock/exact/off/off/off/none/sealed/0/0/0/0/minecraft:bedrock/off"}) {
            PortalRoomSettings parsed = PortalRoomSettings.parse(tag);
            assertSame(PortalRoomDrift.ON, parsed.drift(), tag);
            assertEquals(tag, parsed.toTag(), tag);
        }
    }

    @Test
    @DisplayName("Only a Bedrock room drifts, whatever its drift segment says")
    void onlyBedrockDrifts() {
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            PortalRoomSettings on = PortalRoomSettings.parse(mode.id());
            assertEquals(mode == PortalRoomMode.BEDROCK, on.driftApplies(), mode.name());
            assertEquals(mode == PortalRoomMode.BEDROCK, on.drifts(), mode.name());
            assertEquals(mode == PortalRoomMode.BEDROCK ? PortalRoomDrift.ON : PortalRoomDrift.OFF,
                on.effectiveDrift(), mode.name());
            assertFalse(on.withDrift(PortalRoomDrift.OFF).drifts(), mode.name());
        }
    }

    @Test
    @DisplayName("Off round-trips as a fourteenth segment on a locked room; On is never written")
    void driftOffRoundTrips() {
        PortalRoomSettings sealedOff = PortalRoomSettings.parse("bedrock").withDrift(PortalRoomDrift.OFF);
        assertFalse(sealedOff.drifts());
        String tag = sealedOff.toTag();
        assertTrue(tag.endsWith("/auto/off"), tag);
        assertEquals(14, tag.split("/", -1).length, tag);
        assertSame(PortalRoomDrift.OFF, PortalRoomSettings.parse(tag).drift());
        assertSame(PortalRoomFog.AUTO, PortalRoomSettings.parse(tag).fog());
        assertEquals(tag, PortalRoomSettings.parse(tag).toTag());
        assertEquals("bedrock", sealedOff.withDrift(PortalRoomDrift.ON).toTag());
        assertSame(PortalRoomDrift.OFF, sealedOff.nextDrift().nextDrift().drift());
    }

    @Test
    @DisplayName("An endless room carrying Off from before its walls changed writes no drift segment")
    void driftOffIsNotWrittenWhereItCannotApply() {
        PortalRoomSettings endless = PortalRoomSettings.parse("endless_open/dynamic").withDrift(PortalRoomDrift.OFF);
        assertSame(PortalRoomDrift.OFF, endless.drift());
        assertSame(PortalRoomDrift.OFF, endless.effectiveDrift());
        assertEquals("endless_open/dynamic", endless.toTag());
        // Switching the walls back to a lock brings the author's veto with it.
        assertFalse(endless.withMode(PortalRoomMode.BEDROCK).drifts());
    }

    @Test
    @DisplayName("Every wither carries the drift veto through, and withDrift leaves the rest alone")
    void withersPreserveDrift() {
        PortalRoomSettings off = PortalRoomSettings.parse("bedrock").withDrift(PortalRoomDrift.OFF);
        assertSame(PortalRoomDrift.OFF, off.withMode(PortalRoomMode.ENDLESS_OPEN).drift());
        assertSame(PortalRoomDrift.OFF, off.withCopies(PortalRoomCopies.EXACT).drift());
        assertSame(PortalRoomDrift.OFF, off.withContents(PortalRoomContents.FIT).drift());
        assertSame(PortalRoomDrift.OFF, off.withExits(PortalRoomExits.ON).drift());
        assertSame(PortalRoomDrift.OFF, off.withBooks(PortalRoomBooks.DEFAULT).drift());
        assertSame(PortalRoomDrift.OFF, off.withSky(PortalRoomSky.DAY).drift());
        assertSame(PortalRoomDrift.OFF, off.withFog(PortalRoomFog.ON).drift());
        assertSame(PortalRoomDrift.OFF, off.withDoorWall(PortalRoomDoorWall.SEALED).drift());
        assertSame(PortalRoomDrift.OFF, off.withLock(new PortalRoomLock("minecraft:obsidian")).drift());
        assertSame(PortalRoomDrift.OFF, off.withDoorOffset(new PortalRoomDoorOffset(2)).drift());
        assertSame(PortalRoomDrift.OFF, off.withDoorHeightOffset(new PortalRoomDoorHeightOffset(1)).drift());
        assertSame(PortalRoomDrift.OFF, off.withExitDoorOffset(new PortalRoomDoorOffset(1)).drift());
        assertSame(PortalRoomDrift.OFF, off.withExitDoorHeightOffset(new PortalRoomDoorHeightOffset(1)).drift());
        assertSame(PortalRoomMode.BEDROCK, off.withDrift(PortalRoomDrift.ON).mode());
        assertSame(PortalRoomFog.AUTO, off.withDrift(PortalRoomDrift.ON).fog());
    }

    @Test
    @DisplayName("The longest tag with a seal block, a fog override and a drift veto still fits the packet's cap")
    void longestSealedTagWithDriftFitsTheModeTagCap() {
        String tag = PortalRoomSettings.parse("bedrock")
            .withLock(new PortalRoomLock("a".repeat(PortalRoomLock.BLOCK_ID_MAX)))
            .withDoorOffset(new PortalRoomDoorOffset(-PortalRoomLayout.MAX_WIDTH))
            .withFog(PortalRoomFog.OFF).withDrift(PortalRoomDrift.OFF).toTag();
        assertTrue(tag.length() <= games.brennan.dungeontrain.net.EditorStatusPacket.MODE_TAG_MAX,
            "tag is " + tag.length() + " chars: " + tag);
    }

    @Test
    @DisplayName("The longest tag with a seal block and a fog override still fits the packet's cap")
    void longestSealedTagWithFogFitsTheModeTagCap() {
        String tag = PortalRoomSettings.parse("bedrock")
            .withLock(new PortalRoomLock("a".repeat(PortalRoomLock.BLOCK_ID_MAX)))
            .withDoorOffset(new PortalRoomDoorOffset(-PortalRoomLayout.MAX_WIDTH))
            .withFog(PortalRoomFog.OFF).toTag();
        assertTrue(tag.length() <= games.brennan.dungeontrain.net.EditorStatusPacket.MODE_TAG_MAX,
            "tag is " + tag.length() + " chars: " + tag);
    }

    @Test
    @DisplayName("Setting one control leaves the other two alone")
    void withersAreIndependent() {
        PortalRoomSettings all = new PortalRoomSettings(
            PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.DYNAMIC, PortalRoomContents.FIT);
        assertSame(PortalRoomContents.FIT, all.withMode(PortalRoomMode.VOID).contents());
        assertEquals(PortalRoomCopies.DYNAMIC, all.withMode(PortalRoomMode.VOID).copies());
        assertSame(PortalRoomContents.FIT, all.withCopies(PortalRoomCopies.EXACT).contents());
        assertSame(PortalRoomMode.ENDLESS_REPETITION,
            all.withContents(PortalRoomContents.OFF).mode());
        assertEquals(PortalRoomCopies.DYNAMIC, all.withContents(PortalRoomContents.OFF).copies());
    }

    @Test
    @DisplayName("Parsing is total on both halves — a hand-edited typo stamps a room, not an error")
    void parseIsTotal() {
        assertSame(PortalRoomMode.DEFAULT, PortalRoomSettings.parse(null).mode());
        assertEquals(PortalRoomCopies.DEFAULT, PortalRoomSettings.parse(null).copies());
        assertSame(PortalRoomMode.DEFAULT, PortalRoomSettings.parse("nonsense/rubbish").mode());
        assertEquals(PortalRoomCopies.DEFAULT, PortalRoomSettings.parse("nonsense/rubbish").copies());
        // A good mode with a misspelt sub-mode keeps the mode.
        assertSame(PortalRoomMode.ENDLESS_REPETITION,
            PortalRoomSettings.parse("endless_repetition/dinamic").mode());
        assertEquals(PortalRoomCopies.DEFAULT,
            PortalRoomSettings.parse("endless_repetition/dinamic").copies());
    }

    // ---- extra corridors ----

    @Test
    @DisplayName("An unsaid Exits segment means what the mode wants, not a fixed value")
    void exitsDefaultComesFromTheMode() {
        // The shipped labrynth room's tag, written long before this setting existed. It has to pick
        // up its extra corridors without anybody editing weights.json.
        assertEquals(PortalRoomExits.Kind.ON,
            PortalRoomSettings.parse("endless_repetition/dynamic").exits().kind());
        assertEquals(PortalRoomExits.DEFAULT_EVERY,
            PortalRoomSettings.parse("endless_repetition/dynamic").exits().every());
        // Endless Open has sightlines across it, so the way back stays visible and it lays none.
        assertEquals(PortalRoomExits.Kind.OFF,
            PortalRoomSettings.parse("endless_open").exits().kind());
        assertEquals(PortalRoomExits.Kind.OFF, PortalRoomSettings.parse("bedrock").exits().kind());
    }

    @Test
    @DisplayName("Exits is only written when it differs from what its mode would have done anyway")
    void exitsOmittedAtItsModeDefault() {
        PortalRoomSettings repeating = PortalRoomSettings.DEFAULT
            .withMode(PortalRoomMode.ENDLESS_REPETITION);
        assertEquals("endless_repetition", repeating.toTag());
        assertEquals("endless_repetition/exact/off/off",
            repeating.withExits(PortalRoomExits.OFF).toTag());
        assertEquals("endless_repetition/exact/off/random:5",
            repeating.withExits(new PortalRoomExits(PortalRoomExits.Kind.RANDOM, 5)).toTag());
        // The other way round: an Endless Open room that does lay them has to say so.
        assertEquals("endless_open/exact/off/on",
            PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.ENDLESS_OPEN)
                .withExits(PortalRoomExits.ON).toTag());
    }

    @Test
    @DisplayName("Every four-part settings tag round-trips")
    void exitsRoundTrip() {
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            for (PortalRoomExits.Kind kind : PortalRoomExits.Kind.values()) {
                for (int every : new int[]{PortalRoomExits.MIN_EVERY, 8, 13, PortalRoomExits.MAX_EVERY}) {
                    PortalRoomSettings original = PortalRoomSettings.DEFAULT.withMode(mode)
                        .withExits(new PortalRoomExits(kind, every));
                    PortalRoomSettings back = PortalRoomSettings.parse(original.toTag());
                    assertEquals(mode, back.mode(), original.toTag());
                    // Exits only survives where it means anything; elsewhere it reads as the mode's.
                    PortalRoomExits wrote = original.effectiveExits();
                    PortalRoomExits read = back.effectiveExits();
                    assertEquals(wrote.kind(), read.kind(), original.toTag());
                    // A spacing is only carried when something is being spaced — Off drops it on
                    // purpose, so there is nothing to compare there.
                    if (wrote.lays()) assertEquals(wrote.every(), read.every(), original.toTag());
                }
            }
        }
    }

    @Test
    @DisplayName("A misspelt Exits segment keeps the rest of the tag")
    void exitsParseIsTotal() {
        PortalRoomSettings s = PortalRoomSettings.parse("endless_repetition/dynamic/tile/randm:nine");
        assertSame(PortalRoomMode.ENDLESS_REPETITION, s.mode());
        assertEquals(PortalRoomCopies.DYNAMIC, s.copies());
        assertSame(PortalRoomContents.TILE, s.contents());
        assertEquals(PortalRoomExits.Kind.ON, s.exits().kind());
        assertEquals(PortalRoomExits.DEFAULT_EVERY, s.exits().every());
    }

    @Test
    @DisplayName("Changing the walls re-derives an inherited Exits but never overrides a chosen one")
    void withModeReDerivesOnlyAnInheritedExits() {
        // Never set: Endless Repetition's own default, so switching walls should take Endless Open's.
        PortalRoomSettings inherited = PortalRoomSettings.DEFAULT
            .withMode(PortalRoomMode.ENDLESS_REPETITION);
        assertEquals(PortalRoomExits.Kind.ON, inherited.exits().kind());
        assertEquals(PortalRoomExits.Kind.OFF,
            inherited.withMode(PortalRoomMode.ENDLESS_OPEN).exits().kind());

        // Actually chosen: it survives the switch, spacing and all.
        PortalRoomSettings chosen = inherited.withExits(new PortalRoomExits(PortalRoomExits.Kind.RANDOM, 12));
        PortalRoomSettings moved = chosen.withMode(PortalRoomMode.ENDLESS_OPEN);
        assertEquals(PortalRoomExits.Kind.RANDOM, moved.exits().kind());
        assertEquals(12, moved.exits().every());
    }

    @Test
    @DisplayName("Both endless modes have an Exits control; the sealed ones have nothing to put one in")
    void exitsApplyToBothEndlessModes() {
        assertTrue(PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.ENDLESS_REPETITION).exitsApply());
        assertTrue(PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.ENDLESS_OPEN).exitsApply());
        assertFalse(PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.BEDROCK).exitsApply());
        assertFalse(PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.VOID).exitsApply());

        // A room whose walls were changed to a sealed mode keeps its stored value but must not act
        // on it — there would be no copies for the corridors to stand in.
        PortalRoomSettings offMode = PortalRoomSettings.DEFAULT
            .withMode(PortalRoomMode.ENDLESS_REPETITION)
            .withExits(new PortalRoomExits(PortalRoomExits.Kind.RANDOM, 4))
            .withMode(PortalRoomMode.BEDROCK);
        assertEquals(PortalRoomExits.Kind.RANDOM, offMode.exits().kind());
        assertEquals(PortalRoomExits.Kind.OFF, offMode.effectiveExits().kind());
    }

    // ---- the author lock ----

    /**
     * Every Books value worth sweeping: each kind at its default weights, plus the widest weighting
     * Random can carry — which is what makes the longest-tag assertion below a real worst case.
     */
    /**
     * Every Copies value worth sweeping: each kind, and Single at the longest block id it will
     * store — the worst case for the tag, and so for the packet cap.
     */
    private static java.util.List<PortalRoomCopies> everyCopiesValue() {
        java.util.List<PortalRoomCopies> out = new java.util.ArrayList<>();
        for (PortalRoomCopies.Kind kind : PortalRoomCopies.Kind.values()) {
            out.add(PortalRoomCopies.of(kind));
        }
        out.add(new PortalRoomCopies(PortalRoomCopies.Kind.SINGLE, LONGEST_BLOCK_ID));
        return out;
    }

    /** A block id of exactly {@link PortalRoomCopies#BLOCK_ID_MAX} characters. */
    private static final String LONGEST_BLOCK_ID =
        "minecraft:" + "a".repeat(PortalRoomCopies.BLOCK_ID_MAX - "minecraft:".length());

    private static java.util.List<PortalRoomBooks> everyBooksValue() {
        java.util.List<PortalRoomBooks> out = new java.util.ArrayList<>();
        for (PortalRoomBooks.Kind kind : PortalRoomBooks.Kind.values()) {
            out.add(new PortalRoomBooks(kind));
            out.add(new PortalRoomBooks(kind, PortalRoomBooks.MAX_WEIGHT,
                PortalRoomBooks.MAX_WEIGHT, PortalRoomBooks.MAX_WEIGHT,
                PortalRoomBooks.MAX_BOOK_BOUND, PortalRoomBooks.MAX_BOOK_BOUND));
        }
        return out;
    }

    @Test
    @DisplayName("Books is only written when a room actually locks its books")
    void booksOnlyWrittenWhenSet() {
        // Off is the default, so every tag written before this setting existed is re-written unchanged.
        assertEquals("bedrock", PortalRoomSettings.parse("bedrock").toTag());
        assertEquals("endless_repetition/dynamic/fit",
            PortalRoomSettings.parse("endless_repetition/dynamic/fit").toTag());

        // Set, and the earlier segments appear in front of it as placeholders — including an Exits
        // segment the author never chose, because a positional segment cannot be skipped.
        assertEquals("bedrock/exact/off/off/mix",
            PortalRoomSettings.parse("bedrock")
                .withBooks(new PortalRoomBooks(PortalRoomBooks.Kind.MIX)).toTag());
    }

    @Test
    @DisplayName("Every five-part settings tag round-trips")
    void booksRoundTrip() {
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            for (PortalRoomContents contents : PortalRoomContents.values()) {
                for (PortalRoomBooks books : everyBooksValue()) {
                    PortalRoomSettings original = PortalRoomSettings.DEFAULT.withMode(mode)
                        .withContents(contents).withBooks(books);
                    PortalRoomSettings back = PortalRoomSettings.parse(original.toTag());
                    assertEquals(mode, back.mode(), original.toTag());
                    assertEquals(contents, back.contents(), original.toTag());
                    assertEquals(books.kind(), back.books().kind(), original.toTag());
                    // Weights survive only where they mean something — off Random they are not
                    // written at all, so that a tag from before Random existed needs no migration.
                    if (books.weightsApply()) {
                        assertEquals(books, back.books(), original.toTag());
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("Tags written before Books existed still read, as rooms that lock nothing")
    void tagsWithoutBooksReadAsUnlocked() {
        assertSame(PortalRoomBooks.Kind.OFF, PortalRoomSettings.parse("bedrock").books().kind());
        assertSame(PortalRoomBooks.Kind.OFF, PortalRoomSettings.parse("endless_repetition/dynamic").books().kind());
        assertSame(PortalRoomBooks.Kind.OFF, PortalRoomSettings.parse("endless_repetition/dynamic/fit").books().kind());
        assertSame(PortalRoomBooks.Kind.OFF,
            PortalRoomSettings.parse("endless_repetition/dynamic/fit/random:12").books().kind());
    }

    @Test
    @DisplayName("A misspelt Books segment leaves the room unlocked without losing the rest")
    void booksParseIsTotal() {
        PortalRoomSettings s = PortalRoomSettings.parse("endless_repetition/dynamic/tile/on/mixx");
        assertSame(PortalRoomMode.ENDLESS_REPETITION, s.mode());
        assertEquals(PortalRoomCopies.DYNAMIC, s.copies());
        assertSame(PortalRoomContents.TILE, s.contents());
        assertEquals(PortalRoomExits.Kind.ON, s.exits().kind());
        assertSame(PortalRoomBooks.Kind.OFF, s.books().kind());
    }

    @Test
    @DisplayName("Setting the author lock leaves every other control alone")
    void withBooksLeavesTheRestAlone() {
        PortalRoomSettings before = PortalRoomSettings.DEFAULT
            .withMode(PortalRoomMode.ENDLESS_REPETITION)
            .withCopies(PortalRoomCopies.DYNAMIC)
            .withContents(PortalRoomContents.TILE)
            .withExits(new PortalRoomExits(PortalRoomExits.Kind.RANDOM, 9));
        PortalRoomSettings after = before.withBooks(new PortalRoomBooks(PortalRoomBooks.Kind.MIX));

        assertSame(before.mode(), after.mode());
        assertSame(before.copies(), after.copies());
        assertSame(before.contents(), after.contents());
        assertEquals(before.exits(), after.exits());
        assertSame(PortalRoomBooks.Kind.MIX, after.books().kind());
        // ...and it survives a walls change, which re-derives Exits but has no opinion on books.
        assertSame(PortalRoomBooks.Kind.MIX,
            after.withMode(PortalRoomMode.BEDROCK).books().kind());
    }

    @Test
    @DisplayName("The longest tag any room can write still fits the editor status packet")
    void longestTagFitsThePacket() {
        // The packet caps this string, and every segment eats into that cap — so the worst case is
        // asserted here rather than reasoned about, and a future seventh setting fails this test
        // first instead of failing a writeUtf on a live server. Sky is in the product because it is
        // the one that pushed the worst case up by a whole segment when it was added.
        String longest = "";
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            for (PortalRoomCopies copies : everyCopiesValue()) {
                for (PortalRoomContents contents : PortalRoomContents.values()) {
                    for (PortalRoomBooks books : everyBooksValue()) {
                        for (PortalRoomSky sky : PortalRoomSky.values()) {
                            PortalRoomExits widest = new PortalRoomExits(PortalRoomExits.Kind.RANDOM,
                                PortalRoomExits.MAX_EVERY, PortalRoomExits.MOVE_ALWAYS);
                            String tag = new PortalRoomSettings(mode, copies, contents, widest,
                                books, sky).toTag();
                            if (tag.length() > longest.length()) longest = tag;
                        }
                    }
                }
            }
        }
        assertTrue(longest.length() <= games.brennan.dungeontrain.net.EditorStatusPacket.MODE_TAG_MAX,
            "longest room tag '" + longest + "' is " + longest.length() + " chars, over the packet cap");
    }

    // ---- The seal block ----

    @Test
    @DisplayName("A sealed room keeps the block its author picked through a round trip")
    void lockBlockRoundTrips() {
        String tag = PortalRoomSettings.DEFAULT.withLockBlock("minecraft:obsidian").toTag();
        PortalRoomSettings back = PortalRoomSettings.parse(tag);
        assertEquals("minecraft:obsidian", back.lock().blockId());
        assertEquals(tag, back.toTag());
        assertTrue(tag.length() <= games.brennan.dungeontrain.net.EditorStatusPacket.MODE_TAG_MAX,
            "tag is " + tag.length() + " chars: " + tag);
    }

    @Test
    @DisplayName("Bedrock writes no segment, so every tag ever written is re-written unchanged")
    void defaultLockAddsNothingToTheTag() {
        assertEquals("bedrock", PortalRoomSettings.DEFAULT.toTag());
        assertEquals("bedrock",
            PortalRoomSettings.DEFAULT.withLockBlock(PortalRoomLock.DEFAULT_BLOCK).toTag());
        for (String tag : new String[] {
            "bedrock", "endless_open", "endless_repetition/dynamic",
            "bedrock/exact/fit", "chunk_dimension"
        }) {
            assertEquals(PortalRoomLock.DEFAULT, PortalRoomSettings.parse(tag).lock(), tag);
            assertEquals(tag, PortalRoomSettings.parse(tag).toTag(), tag);
        }
    }

    @Test
    @DisplayName("Air is stored like any other block — the author asking for no shell")
    void airLockRoundTrips() {
        String tag = PortalRoomSettings.DEFAULT.withLockBlock(PortalRoomLock.AIR_BLOCK).toTag();
        assertTrue(PortalRoomSettings.parse(tag).lock().isAir(), tag);
    }

    @Test
    @DisplayName("Both sealing modes read the block; the modes that seal nothing fall back to bedrock")
    void lockAppliesToTheSealingModesOnly() {
        for (PortalRoomMode mode : PortalRoomMode.values()) {
            PortalRoomSettings settings =
                PortalRoomSettings.DEFAULT.withMode(mode).withLockBlock("minecraft:obsidian");
            assertEquals(mode.sealsRoomBox(), settings.lockApplies(), mode.id());
            assertEquals(mode.sealsRoomBox() ? "minecraft:obsidian" : PortalRoomLock.DEFAULT_BLOCK,
                settings.effectiveLock().blockId(), mode.id());
            // The raw value survives the trip through a mode that cannot use it, so switching the
            // walls away and back does not lose the block the author picked.
            assertEquals("minecraft:obsidian",
                settings.withMode(PortalRoomMode.BEDROCK).effectiveLock().blockId(), mode.id());
        }
    }

    @Test
    @DisplayName("A sealed room carrying every other setting still fits the packet's cap")
    void longestSealedTagFitsTheModeTagCap() {
        String tag = new PortalRoomSettings(PortalRoomMode.CHUNK_DIMENSION,
            new PortalRoomCopies(PortalRoomCopies.Kind.SINGLE,
                "a".repeat(PortalRoomCopies.BLOCK_ID_MAX)),
            PortalRoomContents.TILE,
            new PortalRoomExits(PortalRoomExits.Kind.RANDOM,
                PortalRoomExits.MAX_EVERY, PortalRoomExits.MOVE_ALWAYS),
            PortalRoomBooks.DEFAULT, PortalRoomSky.END, PortalRoomDoorWall.REPEATED,
            new PortalRoomDoorOffset(-PortalRoomLayout.MAX_WIDTH),
            PortalRoomDoorHeightOffset.DEFAULT, null, null,
            new PortalRoomLock("m".repeat(PortalRoomLock.BLOCK_ID_MAX))).toTag();
        assertTrue(tag.length() <= games.brennan.dungeontrain.net.EditorStatusPacket.MODE_TAG_MAX,
            "tag is " + tag.length() + " chars: " + tag);
    }

    // ---- Single, which is Endless Open's alone ----

    @Test
    @DisplayName("An Endless Open room keeps Single, and the block it repeats, through a round trip")
    void singleRoundTripsUnderEndlessOpen() {
        PortalRoomSettings open = PortalRoomSettings.DEFAULT
            .withMode(PortalRoomMode.ENDLESS_OPEN)
            .withCopies(new PortalRoomCopies(PortalRoomCopies.Kind.SINGLE, "minecraft:sandstone"));

        assertEquals("endless_open/single:minecraft:sandstone", open.toTag());

        PortalRoomSettings back = PortalRoomSettings.parse(open.toTag());
        assertEquals(PortalRoomCopies.Kind.SINGLE, back.effectiveCopies().kind());
        assertEquals("minecraft:sandstone", back.effectiveCopies().blockId());
    }

    @Test
    @DisplayName("Endless Repetition reads Single back as Exact — a tile there is a whole room")
    void singleDoesNotApplyUnderEndlessRepetition() {
        PortalRoomSettings repetition = PortalRoomSettings.DEFAULT
            .withMode(PortalRoomMode.ENDLESS_REPETITION)
            .withCopies(new PortalRoomCopies(PortalRoomCopies.Kind.SINGLE, "minecraft:sandstone"));

        assertEquals(PortalRoomCopies.Kind.EXACT, repetition.effectiveCopies().kind());
        // And the tag written is the effective value, so nothing downstream has to re-derive it.
        assertEquals("endless_repetition", repetition.toTag());
    }

    @Test
    @DisplayName("A sealed room reads Single back as Exact too — it appends no tiles at all")
    void singleDoesNotApplyWithoutTiling() {
        PortalRoomSettings sealed = PortalRoomSettings.DEFAULT
            .withMode(PortalRoomMode.BEDROCK)
            .withCopies(PortalRoomCopies.of(PortalRoomCopies.Kind.SINGLE));

        assertEquals(PortalRoomCopies.DEFAULT, sealed.effectiveCopies());
    }

    @Test
    @DisplayName("The Copies cycle offers Single under Endless Open and skips it everywhere else")
    void copiesCycleOffersSingleOnlyWhereItApplies() {
        PortalRoomSettings open = PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.ENDLESS_OPEN);
        assertEquals(PortalRoomCopies.Kind.DYNAMIC, open.nextCopies().copies().kind());
        assertEquals(PortalRoomCopies.Kind.SINGLE, open.nextCopies().nextCopies().copies().kind());

        PortalRoomSettings repetition =
            PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.ENDLESS_REPETITION);
        assertEquals(PortalRoomCopies.Kind.DYNAMIC, repetition.nextCopies().copies().kind());
        // Straight back to Exact rather than stopping on an option this mode cannot use.
        assertEquals(PortalRoomCopies.Kind.EXACT,
            repetition.nextCopies().nextCopies().copies().kind());
    }

    @Test
    @DisplayName("A walls change carries the block across in hand, and drops it once saved elsewhere")
    void theBlockSurvivesAWallsChangeButNotASaveUnderOtherWalls() {
        PortalRoomSettings open = PortalRoomSettings.DEFAULT
            .withMode(PortalRoomMode.ENDLESS_OPEN)
            .withCopiesBlock("minecraft:sandstone");

        // In hand, the trip is lossless: withMode changes what the setting means, not what it says.
        PortalRoomSettings andBack = open
            .withMode(PortalRoomMode.ENDLESS_REPETITION)
            .withMode(PortalRoomMode.ENDLESS_OPEN);
        assertEquals("minecraft:sandstone", andBack.copies().blockId());

        // Saved under walls that cannot use it, it is not written — the same rule Copies has always
        // followed for a room whose walls stopped repeating, and the same one Exits follows. An
        // author who parks a room on Endless Repetition picks their block again on the way back.
        String parked = open.withMode(PortalRoomMode.ENDLESS_REPETITION).toTag();
        assertEquals(PortalRoomCopies.DEFAULT_BLOCK,
            PortalRoomSettings.parse(parked).withMode(PortalRoomMode.ENDLESS_OPEN)
                .copies().blockId());
    }

    @Test
    @DisplayName("Both endless modes append tiles, so both have a Copies control")
    void copiesApplyToBothEndlessModes() {
        assertTrue(PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.ENDLESS_REPETITION).copiesApply());
        assertTrue(PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.ENDLESS_OPEN).copiesApply());
        assertFalse(PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.BEDROCK).copiesApply());
        assertFalse(PortalRoomSettings.DEFAULT.withMode(PortalRoomMode.VOID).copiesApply());
    }

    // ---- the seed each copy rolls from ----

    @Test
    @DisplayName("Exact: every copy shares the base room's roll, so the hall is one room repeated")
    void exactGivesEveryCopyTheSameRoll() {
        PortalStructure s = structure(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.EXACT);
        int base = s.variantIndexFor(PortalRoomTiling.Tile.BASE, PAIR);
        for (PortalRoomTiling.Tile tile : new PortalRoomTiling.Tile[]{
            new PortalRoomTiling.Tile(1, 0), new PortalRoomTiling.Tile(0, 3),
            new PortalRoomTiling.Tile(-4, -2)}) {
            assertEquals(base, s.variantIndexFor(tile, PAIR), tile.toString());
        }
    }

    @Test
    @DisplayName("Dynamic: copies differ from one another")
    void dynamicGivesCopiesDifferentRolls() {
        PortalStructure s = structure(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.DYNAMIC);
        Set<Integer> seen = new HashSet<>();
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                seen.add(s.variantIndexFor(new PortalRoomTiling.Tile(x, z), PAIR));
            }
        }
        // 49 positions; a handful of hash collisions would be tolerable, wholesale sameness is not.
        assertTrue(seen.size() > 40, "only " + seen.size() + " distinct rolls across 49 copies");
        assertNotEquals(s.variantIndexFor(PortalRoomTiling.Tile.BASE, PAIR),
            s.variantIndexFor(new PortalRoomTiling.Tile(1, 0), PAIR));
    }

    @Test
    @DisplayName("Endless Open honours Copies too — its floor and ceiling reroll per tile")
    void endlessOpenRollsPerTileUnderDynamic() {
        PortalRoomTiling.Tile away = new PortalRoomTiling.Tile(2, -1);

        PortalStructure dynamic = structure(PortalRoomMode.ENDLESS_OPEN, PortalRoomCopies.DYNAMIC);
        assertNotEquals(dynamic.variantIndexFor(PortalRoomTiling.Tile.BASE, PAIR),
            dynamic.variantIndexFor(away, PAIR));

        PortalStructure exact = structure(PortalRoomMode.ENDLESS_OPEN, PortalRoomCopies.EXACT);
        assertEquals(exact.variantIndexFor(PortalRoomTiling.Tile.BASE, PAIR),
            exact.variantIndexFor(away, PAIR));
    }

    @Test
    @DisplayName("Dynamic is a pure function of position — walking back finds the room you left")
    void dynamicIsDeterministicPerCopy() {
        PortalRoomTiling.Tile tile = new PortalRoomTiling.Tile(2, -3);

        // Same room, asked twice, and again through a structure rebuilt from scratch: the roll a
        // copy gets cannot depend on when it was stamped, or retiring and re-stamping one as the
        // window slides would refill its chests.
        PortalStructure first = structure(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.DYNAMIC);
        PortalStructure second = structure(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.DYNAMIC)
            .withTiling(PortalRoomTiling.base().with(tile));

        assertEquals(first.variantIndexFor(tile, PAIR), first.variantIndexFor(tile, PAIR));
        assertEquals(first.variantIndexFor(tile, PAIR), second.variantIndexFor(tile, PAIR));
    }

    @Test
    @DisplayName("Two pairs that rolled the same room name still roll different rooms")
    void differentPairsRollDifferently() {
        // The bug this pair key was added for: the index used to be the room name's hash and nothing
        // else, so every portal on the train that drew 'singlepillar' was byte-identical to the last
        // one — same block variants, same chests, same furnishing.
        PortalStructure s = structure(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.EXACT);

        Set<Integer> seen = new HashSet<>();
        for (int pairKey = 0; pairKey < 40; pairKey++) {
            seen.add(s.variantIndexFor(PortalRoomTiling.Tile.BASE, pairKey));
        }
        assertTrue(seen.size() > 35, "only " + seen.size() + " distinct rolls across 40 pairs");
    }

    @Test
    @DisplayName("A pair's roll depends on where it is, never on when it was stamped")
    void samePairRollsTheSameEveryStamp() {
        PortalRoomTiling.Tile tile = new PortalRoomTiling.Tile(-2, 1);

        // The train drifted and the whole structure was re-stamped somewhere else, with a different
        // set of copies standing. Same pair, so the room the player walks back into is the one they
        // left — chests included. Re-rolling here would refill them every time the window slid.
        PortalStructure planned = structure(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.DYNAMIC);
        PortalStructure reStamped = planned.movedTo(ORIGIN.offset(4096, 0, 0))
            .withTiling(PortalRoomTiling.base().with(tile));

        assertEquals(planned.variantIndexFor(tile, PAIR), reStamped.variantIndexFor(tile, PAIR));
    }

    @Test
    @DisplayName("Two different rooms roll differently even at the same copy position")
    void differentRoomsRollDifferently() {
        PortalStructure a = new PortalStructure(ORIGIN, "alpha", PortalRoomLayout.builtInSize(DIMS),
            new PortalRoomSettings(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.DYNAMIC),
            PortalRoomTiling.base());
        PortalStructure b = new PortalStructure(ORIGIN, "beta", PortalRoomLayout.builtInSize(DIMS),
            new PortalRoomSettings(PortalRoomMode.ENDLESS_REPETITION, PortalRoomCopies.DYNAMIC),
            PortalRoomTiling.base());
        assertNotEquals(a.variantIndexFor(PortalRoomTiling.Tile.BASE, PAIR),
            b.variantIndexFor(PortalRoomTiling.Tile.BASE, PAIR));
    }

    @Test
    @DisplayName("A room says nothing about its sky unless its template asked for one")
    void skyDefaultsToOff() {
        assertSame(PortalRoomSky.NONE, PortalRoomSettings.DEFAULT.sky());
        assertSame(PortalRoomSky.NONE, PortalRoomSettings.parse("void").sky());
        // Every tag written before Sky existed — one to five segments — still reads as an unlit room.
        assertSame(PortalRoomSky.NONE, PortalRoomSettings.parse("endless_repetition/dynamic").sky());
        assertSame(PortalRoomSky.NONE,
            PortalRoomSettings.parse("endless_repetition/dynamic/fit/on/mix").sky());
        // ...and is re-written unchanged, rather than growing a segment for nothing.
        assertEquals("void", PortalRoomSettings.parse("void").toTag());
    }

    @Test
    @DisplayName("a pre-rename 'bedrockless' tag keeps every segment and re-writes itself as 'void'")
    void legacyBedrocklessTagUpgradesOnWrite() {
        PortalRoomSettings bare = PortalRoomSettings.parse("bedrockless");
        assertSame(PortalRoomMode.VOID, bare.mode());
        assertEquals("void", bare.toTag());

        PortalRoomSettings full = PortalRoomSettings.parse("bedrockless/exact/fit");
        PortalRoomSettings current = PortalRoomSettings.parse("void/exact/fit");
        assertEquals(current, full);
        assertEquals("void/exact/fit", full.toTag());

        String longTag = "/exact/off/off/off/day/sealed/0/0/0/0/minecraft:bedrock/off";
        assertEquals(PortalRoomSettings.parse("void" + longTag),
            PortalRoomSettings.parse("bedrockless" + longTag));
    }

    @Test
    @DisplayName("a pre-rename 'bedrock_lock' tag keeps every segment and re-writes itself as 'bedrock'")
    void legacyBedrockLockTagUpgradesOnWrite() {
        assertSame(PortalRoomMode.BEDROCK, PortalRoomSettings.parse("bedrock_lock").mode());
        assertEquals(PortalRoomSettings.parse("bedrock/exact/off/off/off/day"),
            PortalRoomSettings.parse("bedrock_lock/exact/off/off/off/day"));
        assertEquals(PortalRoomSettings.parse("bedrock/exact/off/off/off/day").toTag(),
            PortalRoomSettings.parse("bedrock_lock/exact/off/off/off/day").toTag());
        assertTrue(PortalRoomSettings.parse("bedrock_lock/exact/off/off/off/day").toTag().startsWith("bedrock/"));
    }

    @Test
    @DisplayName("A sky round-trips through the tag, placeholders and all")
    void skyRoundTrips() {
        for (PortalRoomSky sky : PortalRoomSky.values()) {
            PortalRoomSettings original = PortalRoomSettings.DEFAULT.withSky(sky);
            assertSame(sky, PortalRoomSettings.parse(original.toTag()).sky(), original.toTag());
        }
        // The segments are positional, so the four in front of Sky are written as their own
        // defaults and must read back as exactly that.
        PortalRoomSettings day = PortalRoomSettings.DEFAULT.withSky(PortalRoomSky.DAY);
        PortalRoomSettings back = PortalRoomSettings.parse(day.toTag());
        assertEquals(PortalRoomSettings.DEFAULT.copies(), back.copies());
        assertSame(PortalRoomSettings.DEFAULT.contents(), back.contents());
        assertEquals(PortalRoomSettings.DEFAULT.books(), back.books());
    }

    @Test
    @DisplayName("The shipped tags the templates were opted in with mean what they say")
    void shippedSkyTagsParse() {
        assertSame(PortalRoomSky.DAY,
            PortalRoomSettings.parse("void/exact/off/off/off/day").sky());
        assertSame(PortalRoomSky.END,
            PortalRoomSettings.parse("void/exact/off/off/off/end").sky());
        assertSame(PortalRoomSky.DAY,
            PortalRoomSettings.parse("bedrock/exact/off/off/off/day").sky());
        // window_contents carries a real Contents value in front of its sky.
        PortalRoomSettings furnished =
            PortalRoomSettings.parse("void/exact/fit/off/off/day");
        assertSame(PortalRoomSky.DAY, furnished.sky());
        assertSame(PortalRoomContents.FIT, furnished.contents());
    }

    @Test
    @DisplayName("An unreadable sky stamps an unlit room rather than failing the pair's stamp")
    void skyParseIsTotal() {
        assertSame(PortalRoomSky.NONE,
            PortalRoomSettings.parse("void/exact/off/off/off/daylihgt").sky());
        assertSame(PortalRoomSky.NONE, PortalRoomSky.parse(""));
        assertSame(PortalRoomSky.NONE, PortalRoomSky.parse(null));
        // What a client on a different build than the server is sent.
        assertSame(PortalRoomSky.NONE, PortalRoomSky.byOrdinal(-1));
        assertSame(PortalRoomSky.NONE, PortalRoomSky.byOrdinal(99));
        assertSame(PortalRoomSky.DAY, PortalRoomSky.byOrdinal(PortalRoomSky.DAY.ordinal()));
    }

    @Test
    @DisplayName("Only the clock-following sky lets the lightmap darken")
    void onlyCyclePinsNothing() {
        assertFalse(PortalRoomSky.NONE.pinsDaylight());
        assertFalse(PortalRoomSky.CYCLE.pinsDaylight());
        assertTrue(PortalRoomSky.CYCLE.lights());
        assertFalse(PortalRoomSky.NIGHT.pinsDaylight());
        assertTrue(PortalRoomSky.NIGHT.lights());
        assertTrue(PortalRoomSky.DAY.pinsDaylight());
        assertTrue(PortalRoomSky.NETHER.pinsDaylight());
        assertTrue(PortalRoomSky.END.pinsDaylight());
    }

    @Test
    @DisplayName("Switching a sky on and back off leaves the tag exactly as it found it")
    void skyRoundTripLeavesNoChurn() {
        // Regression: toTag used to test the Books segment by identity, and parse builds a new
        // instance for an "off" segment rather than returning DEFAULT. Cycling Sky writes that
        // placeholder on the way through, so a room set to Daylight and back used to come to rest
        // one segment longer than it started — permanent churn in weights.json for no change at all.
        for (String original : new String[]{"bedrock", "endless_open/single:minecraft:stone",
                "endless_repetition/dynamic", "void/exact/fit"}) {
            String lit = PortalRoomSettings.parse(original).withSky(PortalRoomSky.DAY).toTag();
            String back = PortalRoomSettings.parse(lit).withSky(PortalRoomSky.NONE).toTag();
            assertEquals(original, back, "round tripped via " + lit);
        }
    }
    // ---- the room's two doorways ----

    /**
     * A room whose two doorways agree, built the way every real one is: by parsing a nine-segment
     * tag from before the exit door existed.
     *
     * <p>Deliberately not {@code DEFAULT.withDoorOffset(...)} — that moves one door and leaves the
     * other where it was, which is the whole point of {@link #eachDoorMovesAlone} and would make this
     * a room with two different doorways rather than a mirrored one.</p>
     */
    private static PortalRoomSettings mirroredAt(int offset, int heightOffset) {
        return PortalRoomSettings.parse(
            "bedrock/exact/off/off/off/none/sealed/" + offset + "/" + heightOffset);
    }

    @Test
    @DisplayName("An exit door is absent from every tag ever written, and reads back mirroring the entry one")
    void exitDoor_isAbsentFromEveryOlderTag() {
        // The nine-segment tag PR #1187 wrote, at a door two blocks off centre and three up.
        PortalRoomSettings nine = PortalRoomSettings.parse(
            "endless_repetition/dynamic/fit/random:12/signature/day/sealed/2/3");
        assertEquals(2, nine.doorOffset().value());
        assertEquals(3, nine.doorHeightOffset().value());
        assertEquals(nine.doorOffset(), nine.exitDoorOffset());
        assertEquals(nine.doorHeightOffset(), nine.exitDoorHeightOffset());
        assertFalse(nine.doorsDiffer(), "a tag that never named an exit door has one, mirrored");

        // And the bare mode id every stock room still carries.
        PortalRoomSettings bare = PortalRoomSettings.parse("bedrock");
        assertFalse(bare.doorsDiffer());
        assertEquals("bedrock", bare.toTag());
    }

    @Test
    @DisplayName("Two doors placed apart round-trip through the tag; two that agree stay out of it")
    void exitDoor_roundTripsOnlyWhenItDiffers() {
        // A room mirrored the way every real one is: a tag written before the exit door existed.
        PortalRoomSettings mirrored = mirroredAt(2, 3);
        // Nine segments, exactly as before the exit door existed — the shape most rooms keep forever.
        assertEquals("bedrock/exact/off/off/off/none/sealed/2/3", mirrored.toTag());
        assertFalse(mirrored.doorsDiffer());

        PortalRoomSettings apart = mirrored
            .withExitDoorOffset(new PortalRoomDoorOffset(-4))
            .withExitDoorHeightOffset(new PortalRoomDoorHeightOffset(1));
        assertTrue(apart.doorsDiffer());
        assertEquals("bedrock/exact/off/off/off/none/sealed/2/3/-4/1", apart.toTag());

        PortalRoomSettings reread = PortalRoomSettings.parse(apart.toTag());
        assertEquals(2, reread.doorOffset().value());
        assertEquals(3, reread.doorHeightOffset().value());
        assertEquals(-4, reread.exitDoorOffset().value());
        assertEquals(1, reread.exitDoorHeightOffset().value());
        assertEquals(apart.toTag(), reread.toTag());
    }

    @Test
    @DisplayName("An exit door that differs on ONE axis alone still writes both, since segments are positional")
    void exitDoor_writesBothSegmentsWhenEitherDiffers() {
        PortalRoomSettings zOnly = PortalRoomSettings.DEFAULT
            .withExitDoorOffset(new PortalRoomDoorOffset(5));
        assertTrue(zOnly.doorsDiffer());
        assertEquals("bedrock/exact/off/off/off/none/sealed/0/0/5/0", zOnly.toTag());
        assertEquals(zOnly.toTag(), PortalRoomSettings.parse(zOnly.toTag()).toTag());

        PortalRoomSettings yOnly = PortalRoomSettings.DEFAULT
            .withExitDoorHeightOffset(new PortalRoomDoorHeightOffset(2));
        assertTrue(yOnly.doorsDiffer());
        assertEquals("bedrock/exact/off/off/off/none/sealed/0/0/0/2", yOnly.toTag());
    }

    @Test
    @DisplayName("Placing a door moves only that doorway — never the other one, mirrored or not")
    void eachDoorMovesAlone() {
        // A mirrored room. Moving its ENTRY door leaves the exit door exactly where it was, so the
        // two stop agreeing — which is the author saying so, not a silent decoupling.
        PortalRoomSettings mirrored = mirroredAt(2, 3);
        assertFalse(mirrored.doorsDiffer(), "an older room's doors agree until one is moved");

        PortalRoomSettings entryMoved = mirrored.withDoorOffset(new PortalRoomDoorOffset(5));
        assertEquals(5, entryMoved.doorOffset().value());
        assertEquals(2, entryMoved.exitDoorOffset().value(), "the exit door must not have followed");
        assertEquals(3, entryMoved.doorHeightOffset().value(), "the untouched axis must not move");
        assertEquals(3, entryMoved.exitDoorHeightOffset().value());
        assertTrue(entryMoved.doorsDiffer());
        assertEquals("bedrock/exact/off/off/off/none/sealed/5/3/2/3", entryMoved.toTag());

        // And the mirror image: moving the EXIT door leaves the entry door alone.
        PortalRoomSettings exitMoved = mirrored.withExitDoorOffset(new PortalRoomDoorOffset(-4));
        assertEquals(2, exitMoved.doorOffset().value(), "the entry door must not have followed");
        assertEquals(-4, exitMoved.exitDoorOffset().value());

        // Same on the height axis, in both directions.
        assertEquals(3, mirrored.withDoorHeightOffset(new PortalRoomDoorHeightOffset(6))
            .exitDoorHeightOffset().value());
        assertEquals(3, mirrored.withExitDoorHeightOffset(new PortalRoomDoorHeightOffset(6))
            .doorHeightOffset().value());
    }

    @Test
    @DisplayName("An unreadable exit-door segment reads back mirroring, never as a centred door")
    void exitDoor_survivesAHandEditedTypo() {
        PortalRoomSettings settings = PortalRoomSettings.parse(
            "bedrock/exact/off/off/off/none/sealed/3/2/wat/nope");
        // A present-but-unreadable segment is a value of its own, and every parser in this package
        // is total — so it falls to that segment's default rather than failing the room's stamp.
        assertEquals(0, settings.exitDoorOffset().value());
        assertEquals(0, settings.exitDoorHeightOffset().value());
    }
}
