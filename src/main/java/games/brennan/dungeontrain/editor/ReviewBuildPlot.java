package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.editor.workbench.WorkbenchPlacement;
import games.brennan.dungeontrain.editor.workbench.WorkbenchStagedBuild;
import games.brennan.dungeontrain.portal.PortalClear;
import games.brennan.dungeontrain.portal.PortalCorridorMask;
import games.brennan.dungeontrain.train.CarriageStampGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.Optional;

/**
 * The See Build plot of Review Builds: a build's template as it was saved, in the Workbench's bedrock
 * frame, for looking at only.
 *
 * <p><b>In the sky, on the far side of the editor.</b> Every editor plot stands at {@code Z >= 0}, and the
 * sweeps that erase a category cover only that side, so a plot at {@link #ROW_Z} is never laid over one or
 * erased with one. The test copy stands in the basement, so the two cannot meet either, and up here the
 * build is seen in daylight.</p>
 *
 * <p>Never recorded in the world, unlike a Workbench plot: it lives as long as the look does. A slot that
 * already holds blocks is stepped past, so nothing standing is ever erased for one.</p>
 */
public final class ReviewBuildPlot {

    /** Far enough off the editor's first row that the widest build and its cage stay clear of it. */
    static final int ROW_Z = -160;
    /** How many slots are looked at before giving up. */
    private static final int MAX_SLOTS = 32;
    /** Air between two slots: room to stand back from one without standing in the next. */
    private static final int GAP = 16;

    private ReviewBuildPlot() {}

    /**
     * Stand {@code build} up at the first empty slot at or past {@code anchorX}.
     *
     * @return everything it occupies, cage included; empty when there is no room for it
     */
    public static Optional<BoundingBox> stamp(ServerLevel overworld, WorkbenchStagedBuild build, int anchorX) {
        Vec3i frame = WorkbenchEditor.frameSize(build);
        int inset = WorkbenchEditor.frameInset(build);
        int step = frame.getX() + 2 + GAP;
        for (int slot = 0; slot < MAX_SLOTS; slot++) {
            BlockPos frameOrigin = new BlockPos(anchorX + slot * step, WorkbenchPlacement.PLOT_Y, ROW_Z);
            BoundingBox box = WorkbenchPlacement.boxAt(frameOrigin, frame);
            if (box.maxY() >= overworld.getMaxBuildHeight()) return Optional.empty();
            if (WorkbenchEditor.holdsBlocks(overworld, box)) continue;
            WorkbenchEditor.stampFramed(overworld, build, frameOrigin.offset(inset, inset, inset));
            return Optional.of(box);
        }
        return Optional.empty();
    }

    /** Take the plot in {@code box} down again. */
    public static void erase(ServerLevel overworld, BoundingBox box) {
        CarriageStampGuard.run(() -> PortalClear.clearBoxRelit(overworld, box, PortalCorridorMask.NONE));
    }
}
