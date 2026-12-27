package games.brennan.dungeontrain.block.stage;

import games.brennan.dungeontrain.block.stage.StageWoodFamily.FurnitureKind;
import games.brennan.dungeontrain.template.StagePalette;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Stage furniture and shelf: every wood resolves to a block its mod really ships, and only the carriage set has them. */
final class StageFurnitureTest {

    /** True when the mod jar on the test classpath ships a blockstate for {@code id}. */
    private static boolean shipped(String id) {
        String[] parts = id.split(":", 2);
        return StageFurnitureTest.class.getClassLoader()
            .getResource("assets/" + parts[0] + "/blockstates/" + parts[1] + ".json") != null;
    }

    @Test
    @DisplayName("every wood family's chair, stool, bar stool and shelf is a real block")
    void everyFamilyResolvesToARealBlock() {
        List<String> missing = new ArrayList<>();
        for (StageWoodFamily family : StageWoodFamily.values()) {
            for (FurnitureKind kind : FurnitureKind.values()) {
                String id = family.furniture(kind);
                if (!shipped(id)) missing.add(family.id() + " -> " + id);
            }
            if (!shipped(family.shelf())) missing.add(family.id() + " -> " + family.shelf());
        }
        assertTrue(missing.isEmpty(), "no such block: " + missing);
    }

    @Test
    @DisplayName("woods with their own furniture use it; the rest borrow a close colour")
    void ownFurnitureFirst() {
        assertEquals("betternether:oak_chair", StageWoodFamily.OAK.furniture(FurnitureKind.CHAIR));
        assertEquals("betternether:rubeus_taburet", StageWoodFamily.BN_RUBEUS.furniture(FurnitureKind.TABURET));
        assertEquals("betterend:pythadendron_bar_stool",
            StageWoodFamily.BE_PYTHADENDRON.furniture(FurnitureKind.BAR_STOOL));
        assertEquals("betternether:birch_chair", StageWoodFamily.PALE_OAK.furniture(FurnitureKind.CHAIR));
        assertEquals("minecraft:pale_oak_shelf", StageWoodFamily.PALE_OAK.shelf());
        assertEquals("minecraft:crimson_shelf", StageWoodFamily.BN_RUBEUS.shelf());
    }

    @Test
    @DisplayName("every stage gets furniture through its wood, and the placeholders read it")
    void placeholdersReadTheWood() {
        StagePalette pal = StagePalette.DEFAULT.withWood(StageWoodFamily.WARPED);
        for (PlaceholderBlockSet.Placeholder p : StagePlaceholderBlocks.placeholders()) {
            String target = StagePlaceholderBlocks.effectiveTarget(p, pal);
            switch (p.name()) {
                case "stage_chair" -> assertEquals("betternether:warped_chair", target);
                case "stage_taburet" -> assertEquals("betternether:warped_taburet", target);
                case "stage_bar_stool" -> assertEquals("betternether:warped_bar_stool", target);
                case "stage_shelf" -> assertEquals("minecraft:warped_shelf", target);
                default -> { }
            }
        }
        assertTrue(StagePlaceholderBlocks.names().containsAll(StagePlaceholderBlocks.FURNITURE));
        assertTrue(TrackStagePlaceholderBlocks.names().stream()
            .noneMatch(n -> n.endsWith("chair") || n.endsWith("taburet") || n.endsWith("stool") || n.endsWith("shelf")));
    }
}
