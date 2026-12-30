package games.brennan.dungeontrain.liveroom.wire;

import java.nio.ByteBuffer;

/**
 * Where one player stands, as it crosses between two worlds: 13 bytes.
 *
 * <p>Every field is the number that goes on the wire, so a pose reads back exactly as it was sent.
 * {@link #of} turns blocks and degrees into those numbers; the getters turn them back. Positions are
 * room-local, so the half turn between the two copies of a room is one sign flip per side.</p>
 *
 * @param slot    which player of the sending side this is, 0 first
 * @param x       room-local, 1/128 of a block
 * @param y       room-local, 1/128 of a block
 * @param z       room-local, 1/128 of a block
 * @param yaw     body yaw, 65536 steps a turn
 * @param pitch   -127 (up 90 degrees) to 127 (down 90 degrees)
 * @param headYaw head yaw away from the body, 127 steps to 180 degrees
 * @param flags   {@link #SNEAK} and the others
 * @param hotbar  selected slot in the low four bits, the pose's number in the high four
 */
public record Pose(int slot, int x, int y, int z, int yaw, int pitch, int headYaw, int flags, int hotbar) {

    public static final int BYTES = 13;

    public static final int SNEAK = 1;
    public static final int SPRINT = 1 << 1;
    public static final int SWIM = 1 << 2;
    public static final int GLIDE = 1 << 3;
    public static final int ON_GROUND = 1 << 4;
    public static final int USING_ITEM = 1 << 5;
    public static final int BLOCKING = 1 << 6;

    private static final double STEPS_PER_BLOCK = 128.0;
    private static final float YAW_STEPS_PER_DEGREE = 65536f / 360f;
    private static final float PITCH_STEPS_PER_DEGREE = 127f / 90f;
    private static final float HEAD_STEPS_PER_DEGREE = 127f / 180f;

    /** A pose from blocks and degrees. Anything out of range is held to the nearest value that fits. */
    public static Pose of(int slot, double x, double y, double z, float yawDegrees, float pitchDegrees,
                          float headYawOffsetDegrees, int flags, int hotbarSlot, int poseNumber) {
        return new Pose(slot & 0xff,
            WireBytes.clampI16(Math.round(x * STEPS_PER_BLOCK)),
            WireBytes.clampI16(Math.round(y * STEPS_PER_BLOCK)),
            WireBytes.clampI16(Math.round(z * STEPS_PER_BLOCK)),
            (short) Math.round(yawDegrees * YAW_STEPS_PER_DEGREE),
            clampI8(Math.round(pitchDegrees * PITCH_STEPS_PER_DEGREE)),
            clampI8(Math.round(headYawOffsetDegrees * HEAD_STEPS_PER_DEGREE)),
            flags & 0xff,
            (hotbarSlot & 0x0f) | ((poseNumber & 0x0f) << 4));
    }

    public double blockX() {
        return x / STEPS_PER_BLOCK;
    }

    public double blockY() {
        return y / STEPS_PER_BLOCK;
    }

    public double blockZ() {
        return z / STEPS_PER_BLOCK;
    }

    public float yawDegrees() {
        return yaw / YAW_STEPS_PER_DEGREE;
    }

    public float pitchDegrees() {
        return pitch / PITCH_STEPS_PER_DEGREE;
    }

    public float headYawOffsetDegrees() {
        return headYaw / HEAD_STEPS_PER_DEGREE;
    }

    public boolean has(int flag) {
        return (flags & flag) != 0;
    }

    public int hotbarSlot() {
        return hotbar & 0x0f;
    }

    public int poseNumber() {
        return (hotbar >> 4) & 0x0f;
    }

    void write(ByteBuffer out) {
        out.put((byte) slot);
        out.putShort((short) x).putShort((short) y).putShort((short) z);
        out.putShort((short) yaw);
        out.put((byte) pitch).put((byte) headYaw).put((byte) flags).put((byte) hotbar);
    }

    static Pose read(ByteBuffer in) {
        return new Pose(WireBytes.u8(in), in.getShort(), in.getShort(), in.getShort(), in.getShort(),
            in.get(), in.get(), WireBytes.u8(in), WireBytes.u8(in));
    }

    private static int clampI8(long value) {
        return (int) Math.max(-127, Math.min(127, value));
    }
}
