package games.brennan.dungeontrain.block.stage;

import games.brennan.dungeontrain.template.StagePalette;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Stage Pedestal: which BetterEnd pedestal each stone family gets, and that only the carriage set has it. */
final class StagePedestalTest {

    private static String pedestalFor(StageStoneFamily family) {
        return StagePalette.DEFAULT.withStone(family).pedestal();
    }

    @Test
    @DisplayName("every stone family gets a pedestal that matches it")
    void pedestalByStoneFamily() {
        assertEquals("betterend:andesite_pedestal", pedestalFor(StageStoneFamily.ANDESITE));
        assertEquals("betterend:andesite_pedestal", pedestalFor(StageStoneFamily.STONE));
        assertEquals("betterend:diorite_pedestal", pedestalFor(StageStoneFamily.DIORITE));
        assertEquals("betterend:granite_pedestal", pedestalFor(StageStoneFamily.GRANITE));
        assertEquals("betterend:granite_pedestal", pedestalFor(StageStoneFamily.NETHER_BRICK));
        assertEquals("betterend:quartz_pedestal", pedestalFor(StageStoneFamily.QUARTZ));
        assertEquals("betterend:purpur_pedestal", pedestalFor(StageStoneFamily.PURPUR));
        assertEquals("betterend:flavolite_pedestal", pedestalFor(StageStoneFamily.END_STONE));
        assertEquals("betterend:umbralith_pedestal", pedestalFor(StageStoneFamily.DEEPSLATE));
        assertEquals("betterend:sandy_jadestone_pedestal", pedestalFor(StageStoneFamily.SANDSTONE));
        assertEquals("betterend:azure_jadestone_pedestal", pedestalFor(StageStoneFamily.PRISMARINE));
    }

    @Test
    @DisplayName("a wood stage's pedestal matches its wood, unless its stone was chosen or detected")
    void woodStagesMatchTheirWood() {
        StagePalette warped = StagePalette.DEFAULT.withStone(StageStoneFamily.STONE).withStone(null)
            .withWood(StageWoodFamily.WARPED);
        assertEquals("betterend:azure_jadestone_pedestal", warped.pedestal());
        assertEquals("betterend:flavolite_pedestal", warped.withWood(StageWoodFamily.BIRCH).pedestal());
        assertEquals("betterend:andesite_pedestal", warped.withStone(StageStoneFamily.STONE).pedestal());
        assertEquals("betterend:andesite_pedestal",
            warped.withStone(StageStoneFamily.TUFF).withStone(null).pedestal());
    }

    @Test
    @DisplayName("a per-stage override wins over the derived pedestal")
    void overrideWins() {
        StagePalette pal = StagePalette.DEFAULT.withOverride(StagePlaceholderBlocks.PEDESTAL, "betterend:violecite_pedestal");
        PlaceholderBlockSet.Placeholder p = StagePlaceholderBlocks.placeholders().stream()
            .filter(x -> x.name().equals(StagePlaceholderBlocks.PEDESTAL)).findFirst().orElseThrow();
        assertEquals("betterend:violecite_pedestal", StagePlaceholderBlocks.effectiveTarget(p, pal));
    }

    @Test
    @DisplayName("only the carriage Stage set has a pedestal")
    void carriageSetOnly() {
        assertTrue(StagePlaceholderBlocks.names().contains(StagePlaceholderBlocks.PEDESTAL));
        assertTrue(TrackStagePlaceholderBlocks.names().stream().noneMatch(n -> n.endsWith("pedestal")));
    }
}
