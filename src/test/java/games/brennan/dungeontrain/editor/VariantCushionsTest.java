package games.brennan.dungeontrain.editor;

import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cushion rows in block variants ({@link VariantCushions}): which rows take the Colours option, the
 * spawn-time colour pick with its two stage colours, and the sidecar round trip.
 */
final class VariantCushionsTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static VariantBedColours of(int mask) {
        return new VariantBedColours(mask);
    }

    @Test
    @DisplayName("a cushion item names its colour; other items do not")
    void itemColour() {
        assertEquals(DyeColor.RED, VariantCushions.itemColour(ResourceLocation.withDefaultNamespace("red_cushion")));
        assertEquals(DyeColor.LIGHT_BLUE,
            VariantCushions.itemColour(ResourceLocation.withDefaultNamespace("light_blue_cushion")));
        assertNull(VariantCushions.itemColour(ResourceLocation.withDefaultNamespace("red_bed")));
        assertNull(VariantCushions.itemColour(ResourceLocation.withDefaultNamespace("_cushion")));
        assertNull(VariantCushions.itemColour(ResourceLocation.fromNamespaceAndPath("other", "red_cushion")));
        assertNull(VariantCushions.itemColour(null));
        assertEquals(ResourceLocation.withDefaultNamespace("red_cushion"), VariantCushions.itemId(DyeColor.RED));
    }

    @Test
    @DisplayName("only a white cushion row takes the Colours option")
    void whiteRowGate() {
        assertTrue(VariantCushions.isWhiteCushion(VariantCushions.row(DyeColor.WHITE)));
        assertFalse(VariantCushions.isWhiteCushion(VariantCushions.row(DyeColor.RED)));
        assertNull(VariantCushions.row(DyeColor.WHITE).blockEntityNbt(), "a white row carries no NBT");
        assertEquals(DyeColor.RED, VariantCushions.colourOf(VariantCushions.row(DyeColor.RED).blockEntityNbt()));
        VariantState zombie = VariantState.ofMob(ResourceLocation.withDefaultNamespace("zombie"), null, 1,
            VariantRotation.NONE);
        assertFalse(VariantCushions.isWhiteCushion(zombie));
    }

    @Test
    @DisplayName("a Stage Cushion row is a white cushion with one stage colour on")
    void stageRow() {
        VariantState primary = VariantCushions.stageRow(0);
        assertTrue(VariantCushions.isWhiteCushion(primary));
        assertEquals(VariantBedColours.STAGE_PRIMARY, primary.bedColours().mask());
        assertEquals(VariantBedColours.STAGE_SECONDARY, VariantCushions.stageRow(1).bedColours().mask());
    }

    @Test
    @DisplayName("stage bits toggle, name themselves and parse back; the last colour stays on")
    void stageBits() {
        VariantBedColours c = VariantBedColours.WHITE_ONLY.toggledStage(0);
        assertTrue(c.hasStage(0) && !c.hasStage(1) && c.has(DyeColor.WHITE));
        assertEquals(2, c.count());
        assertEquals(List.of("white", "stage_primary"), c.names());
        assertEquals(c, VariantBedColours.fromNames(c.names()));
        VariantBedColours stageOnly = of(VariantBedColours.STAGE_SECONDARY);
        assertSame(stageOnly, stageOnly.toggledStage(1), "switching off the last colour is ignored");
        assertEquals(List.of("stage_secondary"), stageOnly.names());
        assertNull(VariantBedColours.fromNames(List.of("stage_tertiary")));
    }

    @Test
    @DisplayName("a bed never takes a stage colour")
    void bedIgnoresStage() {
        BlockState bed = Blocks.WHITE_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        assertSame(bed, of(VariantBedColours.STAGE_PRIMARY).apply(bed, 1L, 2L, 3), "stage only: stays white");
        VariantBedColours redAndStage = of(VariantBedColours.bit(DyeColor.RED) | VariantBedColours.STAGE_MASK);
        for (int i = 0; i < 50; i++) {
            assertEquals(Blocks.RED_BED, redAndStage.apply(bed, i, 99L, i).getBlock());
        }
        assertEquals(VariantBedColours.bit(DyeColor.RED), redAndStage.dyesOnly().mask());
    }

    @Test
    @DisplayName("the pick is one of the enabled colours, repeatable, and reaches every one")
    void pick() {
        VariantBedColours c = of(VariantBedColours.bit(DyeColor.RED) | VariantBedColours.bit(DyeColor.BLUE)
            | VariantBedColours.STAGE_MASK);
        Set<DyeColor> seen = EnumSet.noneOf(DyeColor.class);
        for (int i = 0; i < 400; i++) {
            DyeColor a = VariantCushions.pick(c, i * 31L, 7L, i, idx -> idx == 0 ? DyeColor.LIME : DyeColor.PINK);
            assertEquals(a, VariantCushions.pick(c, i * 31L, 7L, i, idx -> idx == 0 ? DyeColor.LIME : DyeColor.PINK));
            seen.add(a);
        }
        assertEquals(EnumSet.of(DyeColor.RED, DyeColor.BLUE, DyeColor.LIME, DyeColor.PINK), seen);
    }

    @Test
    @DisplayName("a row with only the second stage colour asks for index 1")
    void secondStageOnly() {
        VariantBedColours c = of(VariantBedColours.STAGE_SECONDARY);
        for (int i = 0; i < 20; i++) {
            assertEquals(DyeColor.PINK,
                VariantCushions.pick(c, i, 1L, i, idx -> idx == 1 ? DyeColor.PINK : DyeColor.BLACK));
        }
    }

    @Test
    @DisplayName("spawn NBT: a coloured row keeps its colour, a white row gets the rolled one")
    void spawnNbt() {
        VariantState red = VariantCushions.row(DyeColor.RED).withBedColours(of(VariantBedColours.bit(DyeColor.BLUE)));
        assertEquals("red", VariantCushions.spawnNbt(red, 1L, 2L, 3, null).getString(VariantCushions.NBT_COLOUR));
        VariantState blue = VariantCushions.row(DyeColor.WHITE).withBedColours(of(VariantBedColours.bit(DyeColor.BLUE)));
        assertEquals("blue", VariantCushions.spawnNbt(blue, 1L, 2L, 3, null).getString(VariantCushions.NBT_COLOUR));
        assertNull(blue.blockEntityNbt(), "the row itself is not changed");
    }

    @Test
    @DisplayName("a stage colour with no stage in scope takes the default palette's accent")
    void stageDefaultPalette() {
        DyeColor accent = VariantCushions.stageAccent(null, 0);
        assertNotNull(accent);
        assertEquals(accent.getName(),
            VariantCushions.spawnNbt(VariantCushions.stageRow(0), 5L, 6L, 7, null).getString(VariantCushions.NBT_COLOUR));
    }

    @Test
    @DisplayName("the sidecar keeps a cushion row's colours, and writes none for a plain white one")
    void sidecarRoundTrip() {
        HolderLookup.RegistryLookup<Block> blocks = BuiltInRegistries.BLOCK.asLookup();
        VariantState row = VariantCushions.row(DyeColor.WHITE).withBedColours(
            of(VariantBedColours.bit(DyeColor.RED) | VariantBedColours.STAGE_PRIMARY));
        StringBuilder sb = new StringBuilder();
        CarriageVariantBlocks.appendVariantJson(sb, row);
        assertTrue(sb.toString().contains("\"colours\": [\"red\", \"stage_primary\"]"), sb.toString());
        VariantState back = CarriageVariantBlocks.parseVariantElement(
            JsonParser.parseString(sb.toString()), blocks, "test", BlockPos.ZERO);
        assertNotNull(back);
        assertEquals(VariantCushions.ID, back.entityId());
        assertEquals(row.bedColours(), back.bedColours());

        StringBuilder plain = new StringBuilder();
        CarriageVariantBlocks.appendVariantJson(plain, VariantCushions.row(DyeColor.WHITE));
        assertFalse(plain.toString().contains("colours"), plain.toString());
    }
}
