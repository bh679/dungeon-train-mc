package games.brennan.dungeontrain.editor;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.template.Stage;
import games.brennan.dungeontrain.template.StagePalette;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantRegistry;
import games.brennan.dungeontrain.track.variant.TrackVariantStore;
import games.brennan.dungeontrain.track.variant.TrackVariantWeights;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Derives a stage's Track Stage palette ({@link Stage#trackPalette()}): what every
 * {@code trackstage_*} block becomes in that stage. Same rules as {@link StagePaletteBaker#derive},
 * fed by the block usage of the track-side templates (tiles, pillars, adjuncts, tunnels) linked to
 * the stage. A stage with no linked track templates starts from its Stage palette. User state
 * (overrides, locked wood/stone) carries over every re-bake, as for the Stage palette.
 *
 * <p>Only on demand (the Stages tab's re-bake and palette edits), never at server start: the bundled
 * {@code stages.json} carries no track palettes, and an unbaked stage already reads its Stage
 * palette (see {@code TrackStagePlaceholderBlocks#effectivePalette}).</p>
 */
public final class TrackStagePaletteBaker {

    private static final Logger LOGGER = LogUtils.getLogger();

    private TrackStagePaletteBaker() {}

    /** Bake + persist {@code stageId}'s track palette. Empty for an unknown stage. */
    public static Optional<StagePalette> bake(ServerLevel level, String stageId) {
        Optional<Stage> stage = StageStore.get(stageId);
        if (stage.isEmpty()) return Optional.empty();
        StagePalette palette = rebake(level, stage.get());
        try {
            StageStore.saveTrackPalettes(Map.of(stage.get().id(), palette));
            LOGGER.info("[DungeonTrain] Baked track stage palette for {}.", stage.get().id());
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] Failed to persist track stage palette for {}: {}",
                stage.get().id(), e.toString());
        }
        return Optional.of(palette);
    }

    /**
     * The palette an edit starts from: what the stage's Track Stage blocks read right now
     * ({@link games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks#effectivePalette}),
     * so the first override on an unbaked stage changes that one cell and nothing else.
     */
    public static StagePalette current(Stage stage) {
        return games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks.effectivePalette(stage);
    }

    private static StagePalette rebake(ServerLevel level, Stage stage) {
        StagePalette derived = deriveFor(level, stage);
        return stage.trackPalette() == null ? derived : stage.trackPalette().carryUserStateOnto(derived);
    }

    /** A fresh derivation for {@code stage} from its linked track-side templates. */
    public static StagePalette deriveFor(ServerLevel level, Stage stage) {
        List<String> tally = tallyFor(level, stage.id());
        if (tally.isEmpty()) {
            // No linked track templates: start from what the stage's blocks read before any bake.
            return games.brennan.dungeontrain.block.stage.TrackStagePlaceholderBlocks.effectivePalette(
                stage.withTrackPalette(null));
        }
        return StagePaletteBaker.derive(tally, StagePaletteBaker::isFullSolidCube, StagePaletteBaker::exists);
    }

    /** Block ids used by the track-side templates linked to {@code stageId}, most-used first. */
    static List<String> tallyFor(ServerLevel level, String stageId) {
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        Map<String, Integer> counts = new HashMap<>();
        for (TrackKind kind : TrackKind.values()) {
            if (kind == TrackKind.PORTAL_ROOM) continue;
            for (String name : TrackVariantRegistry.namesFor(kind)) {
                if (!stageId.equalsIgnoreCase(TrackVariantWeights.stageIdFor(kind, name))) continue;
                Optional<StructureTemplate> template = TrackVariantStore.get(level, kind, name, dims);
                if (template.isEmpty()) continue;
                for (StructureTemplate.Palette palette : StageBlockIndex.palettesOf(template.get())) {
                    for (StructureTemplate.StructureBlockInfo info : palette.blocks()) {
                        String id = StageBlockIndex.blockId(info.state());
                        if (id != null) counts.merge(id, 1, Integer::sum);
                    }
                }
            }
        }
        List<String> ids = new ArrayList<>(counts.keySet());
        ids.sort((a, b) -> {
            int c = Integer.compare(counts.get(b), counts.get(a));
            return c != 0 ? c : a.compareTo(b);
        });
        return ids;
    }
}
