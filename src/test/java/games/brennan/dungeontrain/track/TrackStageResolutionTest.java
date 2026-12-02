package games.brennan.dungeontrain.track;

import games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks;
import games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks;
import games.brennan.dungeontrain.template.TrackStage;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * A carriage Stage block in a track piece has no carriage stage to resolve by; it resolves as its
 * Track Stage twin would, by the band — instead of standing in the world as a placeholder.
 */
final class TrackStageResolutionTest {

    @Test
    @DisplayName("stage_stone_bricks in a track piece becomes what trackstage_stone_bricks does, in every band")
    void carriageStageBlockResolvesLikeItsTrackTwin() {
        BlockState carriage = StagePlaceholderBlocks.defaultState("stone_bricks");
        BlockState track = TrackStagePlaceholderBlocks.SET.defaultState("stone_bricks");
        for (TrackStage stage : TrackStage.values()) {
            BlockState fromCarriage = TrackStageResolution.resolve(carriage, stage);
            assertEquals(TrackStageResolution.resolve(track, stage), fromCarriage, stage.id());
            assertFalse(StagePlaceholderBlocks.isPlaceholder(fromCarriage), "no placeholder left in " + stage.id());
        }
    }

    @Test
    @DisplayName("An ordinary block passes through unchanged")
    void plainBlockUnchanged() {
        BlockState stone = Blocks.STONE.defaultBlockState();
        assertSame(stone, TrackStageResolution.resolve(stone, TrackStage.DEFAULT));
    }

    @Test
    @DisplayName("A variant's \"nothing\" marker is air in every band, never a block in the world")
    void nothingMarkerIsAir() {
        BlockState marker = games.brennan.dungeontrain.editor.CarriageVariantBlocks.emptyPlaceholder();
        for (TrackStage stage : TrackStage.values()) {
            assertSame(Blocks.AIR.defaultBlockState(), TrackStageResolution.resolve(marker, stage), stage.id());
        }
    }
}
