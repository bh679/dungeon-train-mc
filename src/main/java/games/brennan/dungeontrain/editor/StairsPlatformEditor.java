package games.brennan.dungeontrain.editor;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.template.TemplateStamp;
import games.brennan.dungeontrain.track.variant.FreeSizeTemplates;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantGroup;
import games.brennan.dungeontrain.track.variant.TrackVariantRegistry;
import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Editor resizing for stairs platforms ({@link TrackKind#ADJUNCT_STAIRS_PLATFORM}) — the one
 * free-size kind on the Tracks row.
 *
 * <p>Every axis grows and shrinks at its <b>far</b> end: length at {@code +X}, height at the top,
 * width (out from the corridor) at {@code +Z}. Nothing the author built moves, so block-variant
 * positions stay valid; the world re-centres the platform on its stair column whatever its length
 * (see {@code StairsPlatformStamp}). A resize is non-destructive in the same sense the portal room's
 * is — the live plot is carried across, unsaved blocks included — and nothing reaches disk before the
 * next {@code /dt save}, which bakes the size in.</p>
 *
 * <p>The row uses a fixed stride sized to the cap ({@code TrackSidePlots.variantZ}), so a resize never
 * moves another row's plot. Only a group's members, which stand {@code +X} of their parent, move when
 * the parent's length changes; they are carried across with it.</p>
 */
public final class StairsPlatformEditor {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final TrackKind KIND = TrackKind.ADJUNCT_STAIRS_PLATFORM;

    /** One of a platform's three axes, in the order the menus label them. */
    public enum Axis {
        LENGTH, WIDTH, HEIGHT;

        public int of(Vec3i size) {
            return switch (this) {
                case LENGTH -> size.getX();
                case WIDTH -> size.getZ();
                case HEIGHT -> size.getY();
            };
        }

        public Vec3i with(Vec3i size, int value) {
            return switch (this) {
                case LENGTH -> new Vec3i(value, size.getY(), size.getZ());
                case WIDTH -> new Vec3i(size.getX(), size.getY(), value);
                case HEIGHT -> new Vec3i(size.getX(), value, size.getZ());
            };
        }
    }

    private StairsPlatformEditor() {}

    /** Whether {@code name} is a registered stairs platform. */
    public static boolean exists(String name) {
        return TrackVariantRegistry.find(KIND, name).isPresent();
    }

    /** The size {@code name}'s plot stands at now — its template's, or an unsaved resize. */
    public static Vec3i sizeOf(String name, CarriageDims dims) {
        return FreeSizeTemplates.sizeOf(KIND, name, dims);
    }

    /** Set one axis; returns the size actually applied (clamped). */
    public static Vec3i setAxis(ServerLevel level, String name, Axis axis, int blocks, CarriageDims dims) {
        return setSize(level, name, axis.with(sizeOf(name, dims), blocks), dims);
    }

    /**
     * Restamp {@code name}'s plot at {@code wanted}, clamped to the kind's floor and cap. Returns the
     * size applied; unchanged when it already stood there.
     */
    public static Vec3i setSize(ServerLevel level, String name, Vec3i wanted, CarriageDims dims) {
        Vec3i target = KIND.clampSize(wanted, dims);
        Vec3i before = sizeOf(name, dims);
        if (target.equals(before)) return before;

        // Capture and erase every plot that can move — before the size changes, while the layout
        // still answers with the old origins and footprints.
        Map<String, StructureTemplate> live = new LinkedHashMap<>();
        for (String each : moving(name)) {
            BlockPos origin = TrackSidePlots.plotOrigin(KIND, each, dims);
            Vec3i size = TrackSidePlots.footprint(KIND, each, dims);
            live.put(each, games.brennan.dungeontrain.template.TemplateDecor.capture(level, origin, size, Blocks.AIR));
            EditorPlotBox.erase(level, origin, size, EditorPlotCage.NOTIFY);
        }

        FreeSizeTemplates.pending(KIND, name, target);

        for (Map.Entry<String, StructureTemplate> e : live.entrySet()) {
            BlockPos origin = TrackSidePlots.plotOrigin(KIND, e.getKey(), dims);
            Vec3i size = TrackSidePlots.footprint(KIND, e.getKey(), dims);
            restamp(level, origin, size, e.getValue());
        }
        LOGGER.info("[DungeonTrain] stairs platform '{}' resized {} -> {} (unsaved)", name, before, target);
        return target;
    }

    /**
     * The editor's Reset for a platform: drop any unsaved resize and restamp the plot from disk. The
     * plot is erased at the size it stood at first, so rows a grow added do not survive the revert.
     */
    public static void resetToSaved(ServerLevel level, String name, CarriageDims dims) {
        if (FreeSizeTemplates.hasPending(KIND, name)) {
            for (String each : moving(name)) {
                EditorPlotBox.erase(level, TrackSidePlots.plotOrigin(KIND, each, dims),
                    TrackSidePlots.footprint(KIND, each, dims), EditorPlotCage.NOTIFY);
            }
            FreeSizeTemplates.revert(KIND, name);
            for (String each : moving(name)) {
                TrackSideEditors.adjunct(games.brennan.dungeontrain.track.PillarAdjunct.STAIRS_PLATFORM)
                    .stampPlot(level, new games.brennan.dungeontrain.template.Template.Adjunct(
                        games.brennan.dungeontrain.track.PillarAdjunct.STAIRS_PLATFORM, each), dims);
            }
            return;
        }
        TrackSideEditors.adjunct(games.brennan.dungeontrain.track.PillarAdjunct.STAIRS_PLATFORM)
            .stampPlot(level, new games.brennan.dungeontrain.template.Template.Adjunct(
                games.brennan.dungeontrain.track.PillarAdjunct.STAIRS_PLATFORM, name), dims);
    }

    /** Erase every platform plot, at the largest box any of them could fill. */
    public static void clearAllPlots(ServerLevel level, CarriageDims dims) {
        Vec3i cap = KIND.maxSize(dims);
        for (String name : TrackVariantRegistry.namesFor(KIND)) {
            BlockPos origin = TrackSidePlots.plotOrigin(KIND, name, dims);
            Vec3i size = TrackSidePlots.footprint(KIND, name, dims);
            Vec3i box = new Vec3i(Math.max(size.getX(), cap.getX()), Math.max(size.getY(), cap.getY()),
                Math.max(size.getZ(), cap.getZ()));
            EditorPlotBox.erase(level, origin, box, EditorPlotCage.NOTIFY);
        }
    }

    /** {@code name} alone, or its whole group when it is in one — members stand +X of their parent. */
    private static List<String> moving(String name) {
        String parent = TrackVariantGroupStore.findParentOf(KIND, name).orElse(name);
        Optional<TrackVariantGroup> group = TrackVariantGroupStore.get(KIND, parent);
        List<String> out = new ArrayList<>();
        out.add(parent);
        group.ifPresent(g -> g.members().forEach(m -> out.add(m.id())));
        if (!out.contains(name)) out.add(name);
        return out;
    }

    /** Put a captured plot back at {@code origin}, clipped to {@code size}, and re-cage it. */
    private static void restamp(ServerLevel level, BlockPos origin, Vec3i size, StructureTemplate captured) {
        EditorPlotEntityClearer.discardNonPlayersIn(level, origin.offset(-1, -1, -1),
            new Vec3i(size.getX() + 2, size.getY() + 2, size.getZ() + 2));
        BoundingBox clip = new BoundingBox(origin.getX(), origin.getY(), origin.getZ(),
            origin.getX() + size.getX() - 1, origin.getY() + size.getY() - 1, origin.getZ() + size.getZ() - 1);
        StructurePlaceSettings settings = new StructurePlaceSettings().setIgnoreEntities(true).setBoundingBox(clip);
        TemplateStamp.placeWithDecor(level, origin, captured, settings);
        EditorPlotCage.setOutline(level, origin, size, EditorPlotCage.OUTLINE_BLOCK);
    }
}
