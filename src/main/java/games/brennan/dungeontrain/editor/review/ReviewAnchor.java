package games.brennan.dungeontrain.editor.review;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * Where one of the in-world panels hangs, in the overworld.
 *
 * @param spot   which panel it is
 * @param pos    the cell the panel is centred on, at eye height. The cell may hold a block of the build,
 *               which can put one anywhere, so the panel must not count on the space being empty
 * @param facing the way the panel's front looks: toward whoever is reading it
 */
public record ReviewAnchor(Spot spot, BlockPos pos, Direction facing) {

    /** Sent by ordinal, so add only at the end. */
    public enum Spot { ENTRANCE, EXIT, SEE_BUILD }

    public ReviewAnchor {
        pos = pos.immutable();
    }
}
