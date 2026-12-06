package games.brennan.dungeontrain.net;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Wire-format round trip for {@link EditorRosterPacket}. */
final class EditorRosterPacketTest {

    private static EditorRosterPacket roundTrip(EditorRosterPacket original) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        original.encode(buf);
        EditorRosterPacket decoded = EditorRosterPacket.decode(buf);
        assertFalse(buf.isReadable(), "decode must consume exactly what encode wrote");
        return decoded;
    }

    private static EditorRosterPacket sample() {
        EditorTypeMenusPacket.Variant member = new EditorTypeMenusPacket.Variant(
            "armor2", 5, 0, -1, 1, "CONTENTS", "armor2", "armor2", true, false, List.of(), List.of("desert"));
        EditorTypeMenusPacket.Variant parent = new EditorTypeMenusPacket.Variant(
            "armor", 5, 0, -1, 1, "CONTENTS", "armor", "armor", false, false, List.of(member), List.of());
        EditorTypeMenusPacket.Variant carriage = new EditorTypeMenusPacket.Variant(
            "standard", 19, "CARRIAGES", "standard", "standard", false, false);
        return new EditorRosterPacket(List.of(
            new EditorRosterPacket.Group("carriages", "Carriages", "",
                List.of(new EditorRosterPacket.Entry(carriage, EditorPlotLabelsPacket.NO_WEIGHT))),
            new EditorRosterPacket.Group("contents", "Contents", "",
                List.of(new EditorRosterPacket.Entry(parent, 3)))),
            "contents", new EditorRosterPacket.TrainSize(9, 7, 7));
    }

    @Test
    @DisplayName("groups, entries, nested sub-variants and self weights survive the round trip")
    void roundTrip() {
        EditorRosterPacket decoded = roundTrip(sample());
        assertEquals("contents", decoded.stampedCategoryId());
        assertEquals(2, decoded.groups().size());
        EditorRosterPacket.Group contents = decoded.groups().get(1);
        assertEquals("Contents", contents.typeName());
        assertEquals(3, contents.entries().get(0).selfWeight());
        EditorTypeMenusPacket.Variant parent = contents.entries().get(0).variant();
        assertEquals("armor", parent.name());
        assertEquals(1, parent.subVariants().size());
        assertEquals(List.of("desert"), parent.subVariants().get(0).stageIds());
        assertTrue(parent.subVariants().get(0).isUser());
        assertEquals(EditorPlotLabelsPacket.NO_WEIGHT, decoded.groups().get(0).entries().get(0).selfWeight());
        assertEquals(new EditorRosterPacket.TrainSize(9, 7, 7), decoded.trainSize());
        assertTrue(decoded.trainSize().isKnown());
    }

    @Test
    @DisplayName("every stage's gate, block counts, cap remainder and part count survive the round trip")
    void stagesRoundTrip() {
        EditorTypeMenusPacket.Variant desert = new EditorTypeMenusPacket.Variant(
            "Desert", EditorPlotLabelsPacket.NO_WEIGHT, 10, 40, 5, "stages", "desert", "desert", true, false);
        EditorTypeMenusPacket.Variant bare = new EditorTypeMenusPacket.Variant(
            "bare", EditorPlotLabelsPacket.NO_WEIGHT, 0, -1, 63, "stages", "bare", "bare", true, false);
        EditorRosterPacket packet = new EditorRosterPacket(List.of(), "", EditorRosterPacket.TrainSize.UNKNOWN,
            List.of(
                new EditorRosterPacket.StageEntry(desert, List.of(
                    new StageBlocksSyncPacket.BlockCount("minecraft:sandstone", 120),
                    new StageBlocksSyncPacket.BlockCount("minecraft:cut_sandstone", 7)), 5,
                    List.of("floor:sand_1", "walls:sand_1", "roof:sand_2")),
                new EditorRosterPacket.StageEntry(bare, List.of(), 0, List.of(), null, "wood")));
        EditorRosterPacket decoded = roundTrip(packet);
        assertEquals(2, decoded.stages().size());
        EditorRosterPacket.StageEntry d = decoded.stages().get(0);
        assertEquals("desert", d.id());
        assertEquals("Desert", d.name());
        assertEquals(10, d.stage().minLevel());
        assertEquals(40, d.stage().maxLevel());
        assertEquals(5, d.stage().phaseMask());
        assertEquals(2, d.blocks().size());
        assertEquals("minecraft:sandstone", d.blocks().get(0).blockId());
        assertEquals(120, d.blocks().get(0).count());
        assertEquals(5, d.totalUnique());
        assertEquals(3, d.partCount());
        assertEquals(List.of("floor:sand_1", "walls:sand_1", "roof:sand_2"), d.parts());
        EditorRosterPacket.StageEntry b = decoded.stages().get(1);
        assertTrue(b.blocks().isEmpty());
        assertEquals(EditorRosterPacket.Palette.NONE, b.palette());
        assertEquals(0, b.partCount());
        assertEquals("wood", b.group(), "the stage's family survives");
        assertEquals("", d.group(), "an ungrouped stage stays ungrouped");
    }

    @Test
    @DisplayName("a stage's placeholder palette — entries, families, locks — survives the round trip")
    void paletteRoundTrip() {
        EditorTypeMenusPacket.Variant desert = new EditorTypeMenusPacket.Variant(
            "Desert", EditorPlotLabelsPacket.NO_WEIGHT, 10, 40, 5, "stages", "desert", "desert", true, false);
        EditorRosterPacket.Palette pal = new EditorRosterPacket.Palette(List.of(
            new StagePaletteSyncPacket.Entry("stage_block_1", "minecraft:sandstone", false),
            new StagePaletteSyncPacket.Entry("stage_door", "minecraft:acacia_door", true)),
            "acacia", "sandstone", true, false);
        EditorRosterPacket packet = new EditorRosterPacket(List.of(), "", EditorRosterPacket.TrainSize.UNKNOWN,
            List.of(new EditorRosterPacket.StageEntry(desert, List.of(), 0, List.of(), pal)));
        EditorRosterPacket.Palette back = roundTrip(packet).stages().get(0).palette();
        assertEquals(2, back.entries().size());
        assertEquals("minecraft:acacia_door", back.entry("stage_door").blockId());
        assertTrue(back.entry("stage_door").overridden());
        assertEquals("acacia", back.wood());
        assertEquals("sandstone", back.stone());
        assertTrue(back.woodLocked());
        assertEquals(null, back.entry("nope"));
        assertTrue(!roundTrip(packet).stages().get(0).track(), "a carriage stage");
    }

    @Test
    @DisplayName("a track stage entry keeps its flag and its trackstage palette")
    void trackStageRoundTrip() {
        EditorTypeMenusPacket.Variant nether = new EditorTypeMenusPacket.Variant(
            "Nether", EditorPlotLabelsPacket.NO_WEIGHT, 0, 40, 2, "stages", "nether", "nether", false, false);
        EditorRosterPacket.Palette pal = new EditorRosterPacket.Palette(List.of(
            new StagePaletteSyncPacket.Entry("trackstage_block_1", "minecraft:polished_blackstone_bricks", true)),
            "warped", "blackstone", true, false);
        EditorRosterPacket packet = new EditorRosterPacket(List.of(), "", EditorRosterPacket.TrainSize.UNKNOWN,
            List.of(new EditorRosterPacket.StageEntry(nether, List.of(), 0, List.of(), pal, "", true)));
        EditorRosterPacket.StageEntry back = roundTrip(packet).stages().get(0);
        assertTrue(back.track());
        assertEquals("minecraft:polished_blackstone_bricks", back.palette().entry("trackstage_block_1").blockId());
        assertTrue(back.palette().entry("trackstage_block_1").overridden());
        assertEquals("warped", back.palette().wood());
    }

    @Test
    @DisplayName("building categories and band densities ride with the roster; none sent reads as the defaults")
    void buildingCategoriesRoundTrip() {
        games.brennan.dungeontrain.building.BuildingCategorySettings s =
            games.brennan.dungeontrain.building.BuildingCategorySettings.defaults()
                .with(new games.brennan.dungeontrain.building.BuildingCategory("ruins", "Mossy Ruins",
                    games.brennan.dungeontrain.worldgen.TrainPhase.AMPLIFIED.bit()))
                .withDensity(games.brennan.dungeontrain.worldgen.TrainPhase.AMPLIFIED,
                    games.brennan.dungeontrain.building.BuildingDensity.TOWN);
        EditorRosterPacket packet = new EditorRosterPacket(List.of(), "", EditorRosterPacket.TrainSize.UNKNOWN,
            List.of(), EditorRosterPacket.TunnelGroups.EMPTY, EditorRosterPacket.Layout.UNKNOWN, s);
        assertEquals(s, roundTrip(packet).buildingCategories());
        assertEquals(games.brennan.dungeontrain.building.BuildingCategorySettings.defaults(),
            roundTrip(sample()).buildingCategories());
    }

    @Test
    @DisplayName("the stage-less shape still decodes to an empty stage list")
    void noStagesRoundTrip() {
        assertTrue(roundTrip(sample()).stages().isEmpty());
    }

    @Test
    @DisplayName("a room's tag and box and a contents template's flip axes ride with their entries")
    void roomAndFlipExtrasRoundTrip() {
        EditorTypeMenusPacket.Variant room = new EditorTypeMenusPacket.Variant(
            "labrynth", 3, "PORTALS", "portal_room", "labrynth", false, false);
        EditorTypeMenusPacket.Variant contents = new EditorTypeMenusPacket.Variant(
            "fire", 2, "CONTENTS", "fire", "fire", false, false);
        EditorRosterPacket packet = new EditorRosterPacket(List.of(
            new EditorRosterPacket.Group("portals", "Dimensional Carriage", "portal_room",
                List.of(new EditorRosterPacket.Entry(room, 1).withRoom("endless_repetition/dynamic", 11, 13, 7))),
            new EditorRosterPacket.Group("contents", "Contents", "",
                List.of(new EditorRosterPacket.Entry(contents, 1)
                    .withFlipMask(EditorStatusPacket.FLIP_KNOWN | EditorStatusPacket.FLIP_Z)))),
            "");
        EditorRosterPacket decoded = roundTrip(packet);
        EditorRosterPacket.Entry r = decoded.groups().get(0).entries().get(0);
        assertTrue(r.hasRoom());
        assertEquals("endless_repetition/dynamic", r.roomMode());
        assertEquals(11, r.roomLength());
        assertEquals(13, r.roomWidth());
        assertEquals(7, r.roomHeight());
        assertEquals(EditorStatusPacket.NO_FLIP, r.flipMask());
        EditorRosterPacket.Entry c = decoded.groups().get(1).entries().get(0);
        assertFalse(c.hasRoom());
        assertEquals(EditorStatusPacket.NO_SIZE, c.roomLength());
        assertEquals(EditorStatusPacket.FLIP_KNOWN | EditorStatusPacket.FLIP_Z, c.flipMask());
    }

    @Test
    @DisplayName("a carriage template's size rides with its entry; other rows carry none")
    void shellSizeRoundTrip() {
        EditorTypeMenusPacket.Variant half = new EditorTypeMenusPacket.Variant(
            "halfy", 5, "CARRIAGES", "halfy", "halfy", true, false);
        EditorTypeMenusPacket.Variant contents = new EditorTypeMenusPacket.Variant(
            "fire", 2, "CONTENTS", "fire", "fire", false, false);
        EditorRosterPacket decoded = roundTrip(new EditorRosterPacket(List.of(
            new EditorRosterPacket.Group("carriages", "Carriages", "",
                List.of(new EditorRosterPacket.Entry(half, 1).withShellSize("half"))),
            new EditorRosterPacket.Group("contents", "Contents", "",
                List.of(new EditorRosterPacket.Entry(contents, 1)))), ""));
        assertEquals("half", decoded.groups().get(0).entries().get(0).shellSize());
        assertEquals(EditorRosterPacket.Entry.NO_SHELL_SIZE, decoded.groups().get(1).entries().get(0).shellSize());
    }

    @Test
    @DisplayName("a carriage template's 'carriage blocks win' switch round-trips; other rows carry none")
    void shellWinsRoundTrip() {
        EditorTypeMenusPacket.Variant cargo = new EditorTypeMenusPacket.Variant(
            "cargo", 5, "CARRIAGES", "cargo", "cargo", true, false);
        EditorTypeMenusPacket.Variant standard = new EditorTypeMenusPacket.Variant(
            "standard", 5, "CARRIAGES", "standard", "standard", true, false);
        EditorTypeMenusPacket.Variant contents = new EditorTypeMenusPacket.Variant(
            "fire", 2, "CONTENTS", "fire", "fire", false, false);
        EditorRosterPacket decoded = roundTrip(new EditorRosterPacket(List.of(
            new EditorRosterPacket.Group("carriages", "Carriages", "", List.of(
                new EditorRosterPacket.Entry(cargo, 1).withShellWins(true).withShellSize("full"),
                new EditorRosterPacket.Entry(standard, 1).withShellWins(false))),
            new EditorRosterPacket.Group("contents", "Contents", "",
                List.of(new EditorRosterPacket.Entry(contents, 1)))), ""));
        assertEquals(EditorRosterPacket.Entry.SHELL_WINS_ON, decoded.groups().get(0).entries().get(0).shellWins());
        assertEquals("full", decoded.groups().get(0).entries().get(0).shellSize());
        assertEquals(EditorRosterPacket.Entry.SHELL_WINS_OFF, decoded.groups().get(0).entries().get(1).shellWins());
        assertEquals(EditorRosterPacket.Entry.NO_SHELL_WINS, decoded.groups().get(1).entries().get(0).shellWins());
    }

    @Test
    @DisplayName("an empty roster is buffer-symmetric and normalises a null stamped category")
    void empty() {
        EditorRosterPacket decoded = roundTrip(new EditorRosterPacket(List.of(), null, null));
        assertTrue(decoded.groups().isEmpty());
        assertEquals("", decoded.stampedCategoryId());
        assertFalse(decoded.trainSize().isKnown(), "an unknown footprint leaves the sheet measuring");
    }
}
