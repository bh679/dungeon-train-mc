package games.brennan.dungeontrain.block.stage;

import games.brennan.dungeontrain.template.StagePalette;
import games.brennan.dungeontrain.template.TrackStage;
import games.brennan.dungeontrain.worldgen.TrainPhase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Track Stage set is the Stage catalogue under its own prefix, with its own tab layout and assets. */
final class TrackStagePlaceholderBlocksTest {

    private static final Path ASSETS = games.brennan.dungeontrain.RepoPaths.resources().resolve("assets/dungeontrain");

    @Test
    @DisplayName("every Stage slot has exactly one Track Stage twin, in the same order")
    void twinsEveryStageSlot() {
        List<String> stage = StagePlaceholderBlocks.names();
        List<String> track = TrackStagePlaceholderBlocks.names();
        assertEquals(69, track.size());
        List<String> expected = new ArrayList<>();
        for (String name : stage) {
            if (name.equals(StagePlaceholderBlocks.PEDESTAL) || StagePlaceholderBlocks.FURNITURE.contains(name)
                || StagePlaceholderBlocks.SIGNS.contains(name)) continue; // the carriage set's own slots
            expected.add("trackstage_" + name.substring("stage_".length()));
        }
        assertEquals(expected, track);
    }

    @Test
    @DisplayName("a twin reads the same palette slot as its Stage original")
    void sameSlotTargets() {
        StagePalette pal = new StagePalette(List.of("minecraft:sandstone", "minecraft:red_sandstone"),
            List.of("minecraft:sandstone_stairs"), List.of("minecraft:sandstone_slab"),
            "minecraft:oak_button", "minecraft:oak_pressure_plate", "birch");
        List<PlaceholderBlockSet.Placeholder> stage = StagePlaceholderBlocks.placeholders();
        List<PlaceholderBlockSet.Placeholder> track = TrackStagePlaceholderBlocks.placeholders();
        for (int i = 0; i < track.size(); i++) {
            if (stage.get(i).name().startsWith("stage_stone")) continue; // reads the block registry
            assertEquals(stage.get(i).target().apply(pal), track.get(i).target().apply(pal), track.get(i).name());
        }
    }

    @Test
    @DisplayName("the Track Stage Blocks tab lays out every Track Stage block once, like Stage Blocks")
    void tabLayout() {
        List<String> names = StageBlocksTabLayout.trackNames();
        assertEquals(new HashSet<>(TrackStagePlaceholderBlocks.names()), new HashSet<>(names));
        assertEquals(TrackStagePlaceholderBlocks.names().size(), names.size());
        // Stage Blocks has one row more: the furniture and shelf, which have no Track Stage twins.
        assertEquals(StageBlocksTabLayout.rows().size() - 1, StageBlocksTabLayout.trackRows().size());
        List<String> padded = StageBlocksTabLayout.trackPadded(names, StageBlocksTabLayout.GAP);
        assertEquals(StageBlocksTabLayout.trackRows().size() * StageBlocksTabLayout.COLUMNS, padded.size());
        List<String> short_ = names.subList(1, names.size());
        assertSame(short_, StageBlocksTabLayout.trackPadded(short_, StageBlocksTabLayout.GAP));
    }

    @Test
    @DisplayName("every Track Stage block has a blockstate and item model")
    void assetsPresent() {
        for (String name : TrackStagePlaceholderBlocks.names()) {
            assertTrue(Files.exists(ASSETS.resolve("blockstates/" + name + ".json")), name);
            assertTrue(Files.exists(ASSETS.resolve("models/item/" + name + ".json")), name);
        }
    }

    @Test
    @DisplayName("track stages follow the track bands: Nether, Deeper Dark, everything else Default")
    void bandsByPhase() {
        assertSame(TrackStage.NETHER, TrackStage.forPhase(TrainPhase.NETHER));
        assertSame(TrackStage.DEEPER_DARK, TrackStage.forPhase(TrainPhase.DEEPER_DARK));
        assertSame(TrackStage.DEFAULT, TrackStage.forPhase(TrainPhase.OVERWORLD));
        assertSame(TrackStage.DEFAULT, TrackStage.forPhase(TrainPhase.END));
        assertSame(TrackStage.DEFAULT, TrackStage.forPhase(null));
        assertSame(TrackStage.DEEPER_DARK, TrackStage.byId(" Deeper_Dark ").orElseThrow());
        assertTrue(TrackStage.byId("stone").isEmpty());
    }
}
