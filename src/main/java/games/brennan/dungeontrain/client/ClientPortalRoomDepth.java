package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.PortalRoomDepthPacket;
import games.brennan.dungeontrain.portal.PortalRoomOccupancy;

/**
 * Client-side cache of the portal structure the player is standing in and the shift that makes its
 * debug-screen coordinates read as though it stood on the surface, centred on its room — the sibling of
 * {@link ClientPortalRoomFog} and {@link ClientPortalRoomSky}, and shaped exactly like them.
 *
 * <p><b>It stores a place, not a state.</b> A player who disconnects inside a dimensional carriage
 * never receives the "your coordinates are honest again" message, and would come back reading every
 * Y in the next world a hundred blocks off. Holding the structure's bounds instead means walking out
 * ends the disguise with no message at all, and a disconnect drops the cache along with everything
 * else.</p>
 *
 * <p>Pure logic, no rendering imports — {@code DebugScreenOverlayDepthMixin} is what talks to the
 * debug screen, and {@link DebugScreenDepthLines} is what rewrites its text.</p>
 */
public final class ClientPortalRoomDepth {

    private static volatile PortalRoomDepthPacket region = PortalRoomDepthPacket.none();

    private ClientPortalRoomDepth() {}

    /** Apply a server update. */
    public static void update(PortalRoomDepthPacket packet) {
        region = packet == null ? PortalRoomDepthPacket.none() : packet;
    }

    /** Forget everything. Wired to logging out, so a structure never leaks into the next world. */
    public static void reset() {
        region = PortalRoomDepthPacket.none();
    }

    /**
     * Blocks to add to the X, Y and Z displayed for a camera at {@code (x, y, z)}, or
     * {@link DebugScreenDepthLines.Shift#NONE} for "show the truth": outside any structure, or with
     * the disguise switched off in the client config.
     *
     * <p>The config is read here rather than at the mixin so that every caller gets the same answer,
     * and so that switching it off takes effect on the next frame without anything having to be
     * re-sent.</p>
     */
    public static DebugScreenDepthLines.Shift shiftAt(double x, double y, double z) {
        if (!ClientDisplayConfig.isPortalRoomSurfaceCoordinates()) return DebugScreenDepthLines.Shift.NONE;
        PortalRoomDepthPacket r = region;
        return covers(r, x, y, z)
            ? new DebugScreenDepthLines.Shift(r.xShift(), r.yShift(), r.zShift())
            : DebugScreenDepthLines.Shift.NONE;
    }

    /**
     * Whether {@code (x, y, z)} is inside the portal structure the server last named — the whole of
     * it, corridors and stamped copies included, not just a room's interior.
     *
     * <p>The same box {@link #shiftAt} tests, asked without the surface-coordinates config in the
     * way: that setting is a preference about the debug screen, and a caller that wants to know
     * <em>where the camera is</em> should not have its answer changed by it. Used by
     * {@link DistantHorizonsSuppression}; this is the widest and the only universal "inside a
     * dimensional carriage" region DT sends, since fog and sky are per-room opt-ins.</p>
     */
    public static boolean isInsideStructure(double x, double y, double z) {
        return covers(region, x, y, z);
    }

    /**
     * The structure box around or under {@code (x, y, z)}, or {@code null} clear of it — for a caller that
     * needs to know where the carriage stands, not only whether the camera is in one.
     */
    public static PortalRoomDepthPacket structureAt(double x, double y, double z) {
        PortalRoomDepthPacket r = region;
        return covers(r, x, y, z) ? r : null;
    }

    /**
     * Whether {@code (x, y, z)} is over the roof of the structure the server last named, close enough
     * that the room's look still carries on. Short-lived if wrong: the server takes the region back
     * the moment it stops counting the player as on that roof ({@link PortalRoomOccupancy#roofUnder}).
     */
    static boolean isOverRoof(double x, double y, double z) {
        return overRoof(region, x, y, z);
    }

    /** In the box or over its roof. The box itself never grows: the minimap and seal read its edges. */
    private static boolean covers(PortalRoomDepthPacket r, double x, double y, double z) {
        return r.contains(x, y, z) || overRoof(r, x, y, z);
    }

    private static boolean overRoof(PortalRoomDepthPacket r, double x, double y, double z) {
        return r.applies()
            && y > r.maxY() && y <= r.maxY() + PortalRoomOccupancy.CAMERA_ROOF_MARGIN
            && x >= r.minX() && x <= r.maxX()
            && z >= r.minZ() && z <= r.maxZ();
    }
}
