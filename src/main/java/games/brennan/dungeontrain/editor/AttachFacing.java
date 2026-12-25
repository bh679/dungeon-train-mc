package games.brennan.dungeontrain.editor;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Blocks that hang on a surface (buttons, levers, grindstones): {@code ATTACH_FACE} plus a
 * {@code HORIZONTAL_FACING}. Their rotation slot is the way they point out of the surface they sit
 * on: {@link Direction#UP} on a floor, {@link Direction#DOWN} on a roof, a side on the wall behind.
 *
 * <p>On a floor or roof the horizontal facing is only which way the block lies (its "yaw"). No slot
 * holds it; it stays in the block state as it was placed.</p>
 *
 * <p>Before surfaces were offered, these blocks' masks only turned the horizontal facing, whatever
 * the surface. {@link #legacyState} and {@link #legacyRotation} read such a mask.</p>
 */
public final class AttachFacing {

    private static final int VERTICAL_MASK =
        VariantRotation.maskOf(Direction.UP) | VariantRotation.maskOf(Direction.DOWN);
    static final int HORIZONTAL_MASK = VariantRotation.ALL_DIRS_MASK & ~VERTICAL_MASK;

    private AttachFacing() {}

    /** True for a block that can sit on a floor, wall or roof. */
    public static boolean isAttach(BlockState state) {
        return state != null && state.hasProperty(BlockStateProperties.ATTACH_FACE)
            && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING);
    }

    /** The way {@code state} points out of its surface. */
    static Direction directionOf(BlockState state) {
        return switch (state.getValue(BlockStateProperties.ATTACH_FACE)) {
            case FLOOR -> Direction.UP;
            case CEILING -> Direction.DOWN;
            case WALL -> yawOf(state);
        };
    }

    /** {@code state} moved to the surface {@code out} points away from; its yaw stays on a floor or roof. */
    static BlockState pointing(BlockState state, Direction out) {
        return switch (out) {
            case UP -> state.setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR);
            case DOWN -> state.setValue(BlockStateProperties.ATTACH_FACE, AttachFace.CEILING);
            default -> withYaw(state.setValue(BlockStateProperties.ATTACH_FACE, AttachFace.WALL), out);
        };
    }

    static Direction yawOf(BlockState state) {
        return state.getValue(BlockStateProperties.HORIZONTAL_FACING);
    }

    static BlockState withYaw(BlockState state, Direction yaw) {
        return state.setValue(BlockStateProperties.HORIZONTAL_FACING, yaw);
    }

    /** {@code state} on the same surface and lying the same way as {@code source}. */
    static BlockState withPoseOf(BlockState state, BlockState source) {
        return withYaw(state.setValue(BlockStateProperties.ATTACH_FACE,
            source.getValue(BlockStateProperties.ATTACH_FACE)), yawOf(source));
    }

    static boolean isHorizontal(int slot) {
        return slot >= 0 && (HORIZONTAL_MASK & (1 << slot)) != 0;
    }

    static boolean onWall(BlockState state) {
        return state.getValue(BlockStateProperties.ATTACH_FACE) == AttachFace.WALL;
    }

    /** True when {@code rot} could put {@code state} on a floor or roof. */
    static boolean mayLeaveWall(BlockState state, VariantRotation rot) {
        return rot.isDefault() ? !onWall(state) : (rot.dirMask() & VERTICAL_MASK) != 0;
    }

    // ---------- Masks written before surfaces were offered ----------

    /**
     * The state an old mask stands for: on a floor or roof its first side was the yaw, which now
     * lives in the state. A wall block is unchanged (its sides mean the same as before).
     */
    public static BlockState legacyState(BlockState state, VariantRotation rot) {
        int sides = rot.dirMask() & HORIZONTAL_MASK;
        if (!isAttach(state) || onWall(state) || sides == 0) return state;
        return withYaw(state, Direction.values()[Integer.numberOfTrailingZeros(sides)]);
    }

    /**
     * The rotation an old mask stands for: a floor or roof block stays on its surface; a wall block
     * keeps its sides. Up and down never did anything, so they are dropped rather than read as a
     * surface.
     */
    public static VariantRotation legacyRotation(BlockState state, VariantRotation rot) {
        if (!isAttach(state) || rot.isDefault()) return rot;
        if (!onWall(state)) return VariantRotation.lock(directionOf(state));
        return new VariantRotation(rot.mode(), rot.dirMask() & HORIZONTAL_MASK);
    }

    /** True when an old reader, or {@link #legacyRotation}, would read this mask differently. */
    static boolean needsSurfaceKey(BlockState state, VariantRotation rot) {
        return isAttach(state) && !rot.isDefault()
            && (!onWall(state) || (rot.dirMask() & VERTICAL_MASK) != 0);
    }
}
