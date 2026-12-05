package games.brennan.dungeontrain.editor;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.template.StagePalette;
import games.brennan.dungeontrain.template.TemplateGate;
import games.brennan.dungeontrain.template.TrackStage;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantRegistry;
import games.brennan.dungeontrain.track.variant.TrackVariantStore;
import games.brennan.dungeontrain.track.variant.TrackVariantWeights;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.worldgen.TrainPhase;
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
 * Derives a {@link TrackStage}'s palette — what every {@code trackstage_*} block becomes in that band
 * — with the same rules as {@link StagePaletteBaker#derive}, fed by the block usage of the track-side
 * templates (tiles, pillars, adjuncts, tunnels) that can appear in the band: those whose gate allows
 * one of its phases. User state (overrides, locked wood/stone) carries over every re-bake.
 *
 * <p>On demand only (the Stages tab's re-bake on Tracks, {@code /dungeontrain editor stage trackbake}).
 * The palettes ship baked in {@code track_stages.json}.</p>
 */
public final class TrackStagePaletteBaker {

    private static final Logger LOGGER = LogUtils.getLogger();

    private TrackStagePaletteBaker() {}

    /** Bake + persist {@code stage}'s palette. */
    public static StagePalette bake(ServerLevel level, TrackStage stage) {
        StagePalette derived = derive(level, stage);
        StagePalette palette = TrackStageStore.get(stage).map(p -> p.carryUserStateOnto(derived)).orElse(derived);
        try {
            TrackStageStore.save(stage, palette);
            LOGGER.info("[DungeonTrain] Baked track stage palette for {}.", stage.id());
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] Failed to persist track stage palette for {}: {}", stage.id(), e.toString());
        }
        return palette;
    }

    /** The palette an edit starts from: what the band's blocks read right now. */
    public static StagePalette current(TrackStage stage) {
        return TrackStageStore.paletteOf(stage);
    }

    /** A fresh derivation for {@code stage} from the band's track-side templates. */
    public static StagePalette derive(ServerLevel level, TrackStage stage) {
        return StagePaletteBaker.derive(tallyFor(level, stage), StagePaletteBaker::isFullSolidCube,
            StagePaletteBaker::exists);
    }

    /** Block ids used by the track-side templates that can appear in {@code stage}'s band, most-used first. */
    public static List<String> tallyFor(ServerLevel level, TrackStage stage) {
        return new ArrayList<>(usage(level, stage).keySet());
    }

    /** {@link #tallyFor} with each block's cell count, most-used first. */
    public static Map<String, Integer> usage(ServerLevel level, TrackStage stage) {
        Map<String, Integer> line = usage(level, stage, LINE_KINDS);
        if (!line.isEmpty()) return line;
        // A band with no line templates of its own still bakes, from whatever track-side kinds it has.
        java.util.EnumSet<TrackKind> all = java.util.EnumSet.allOf(TrackKind.class);
        all.remove(TrackKind.PORTAL_ROOM);
        return usage(level, stage, all);
    }

    /**
     * The kinds a band's look is taken from: the line itself — track tiles, the pillar sections and
     * the staircases up them. Not tunnels, stair entrances or platforms: those are dressing, and the
     * tunnels alone hold more blocks than everything else together, so counting them made the
     * overworld band's palette stone bricks and copper when its pillars and track are deepslate,
     * basalt and cobblestone.
     */
    static final java.util.Set<TrackKind> LINE_KINDS = java.util.EnumSet.of(TrackKind.TILE,
        TrackKind.PILLAR_TOP, TrackKind.PILLAR_MIDDLE, TrackKind.PILLAR_BOTTOM, TrackKind.ADJUNCT_STAIRS);

    private static Map<String, Integer> usage(ServerLevel level, TrackStage stage, java.util.Set<TrackKind> kinds) {
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        Map<String, Integer> counts = new HashMap<>();
        for (TrackKind kind : kinds) {
            for (String name : TrackVariantRegistry.namesFor(kind)) {
                if (!inBand(TrackVariantWeights.gateFor(kind, name), stage)) continue;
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
        Map<String, Integer> out = new java.util.LinkedHashMap<>();
        for (String id : ids) out.put(id, counts.get(id));
        return out;
    }

    /** True when a template with {@code gate} can appear in {@code stage}'s band. */
    static boolean inBand(TemplateGate gate, TrackStage stage) {
        for (TrainPhase phase : TrainPhase.values()) {
            if (stage.covers(phase) && gate.phases().contains(phase)) return true;
        }
        return false;
    }
}
