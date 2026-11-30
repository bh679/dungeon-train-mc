package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;

import java.util.List;

/**
 * Where a visitor stands and looks so the TV fills their view: a little way out from the screen's
 * centre along the direction it faces, eyes on the middle of the picture.
 *
 * <p>Pure: the screen's blocks and facing go in, a pose comes out, so every facing is unit-tested.</p>
 */
public final class TributeRoomCamera {

    /**
     * How far out from the screen plane the visitor's eyes stand, in blocks. Far enough back that the
     * room's 5 x 3 TV fills the view at a field of view narrower than the usual 70, so the arrival
     * zoom ({@code TributeArrivalFov}) eases out rather than in.
     */
    public static final double STAND_OFF = 2.5;
    /** A standing player's eye height. */
    public static final double EYE_HEIGHT = 1.62;

    private TributeRoomCamera() {}

    /** A place to stand and a way to look. Yaw and pitch in Minecraft's degrees. */
    public record Pose(double x, double y, double z, float yaw, float pitch) {}

    /** The middle of the picture: the screen blocks' centre, out to their face on the {@code facing} side. */
    public record Centre(double x, double y, double z) {}

    /**
     * The pose for a screen made of {@code screen} blocks whose picture faces {@code facing}, standing
     * with their feet at {@code feetY} (which need not be a whole block: a carpet or slab is stood on).
     *
     * <p>The stand point is {@link #STAND_OFF} out from the screen's face; the look is {@link #aim} at
     * the picture's centre from the eyes {@link #EYE_HEIGHT} above the feet.</p>
     */
    public static Pose facing(List<BlockPos> screen, Direction facing, double feetY) {
        Centre c = centre(screen, facing);
        double x = c.x() + facing.getStepX() * STAND_OFF;
        double z = c.z() + facing.getStepZ() * STAND_OFF;
        float[] look = aim(c, x, feetY + EYE_HEIGHT, z);
        return new Pose(x, feetY, z, look[0], look[1]);
    }

    /** The picture's centre for {@code screen} blocks whose picture faces {@code facing}. */
    public static Centre centre(List<BlockPos> screen, Direction facing) {
        if (screen.isEmpty()) throw new IllegalArgumentException("no screen blocks");
        double cx = 0, cy = 0, cz = 0;
        for (BlockPos p : screen) {
            cx += p.getX() + 0.5;
            cy += p.getY() + 0.5;
            cz += p.getZ() + 0.5;
        }
        cx /= screen.size();
        cy /= screen.size();
        cz /= screen.size();
        // From the block centre to its facing-side face is half a block.
        return new Centre(cx + facing.getStepX() * 0.5, cy, cz + facing.getStepZ() * 0.5);
    }

    /** Yaw and pitch, in Minecraft's degrees, that look from the eye at {@code x,y,z} straight at {@code c}. */
    public static float[] aim(Centre c, double x, double eyeY, double z) {
        double dx = c.x() - x, dy = c.y() - eyeY, dz = c.z() - z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        return new float[] {Mth.wrapDegrees(yaw), pitch};
    }
}
