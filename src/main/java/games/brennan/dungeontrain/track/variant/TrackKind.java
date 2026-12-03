package games.brennan.dungeontrain.track.variant;

import games.brennan.dungeontrain.portal.PortalRoomLayout;
import games.brennan.dungeontrain.track.PillarAdjunct;
import games.brennan.dungeontrain.track.PillarSection;
import games.brennan.dungeontrain.track.TrackPlacer;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.tunnel.TunnelPlacer;
import net.minecraft.core.Vec3i;

import java.util.Locale;

/**
 * Every named-variant template kind that is not carriage-shaped — the open-air
 * track tile, both tunnel kinds (section + portal), the three pillar column
 * sections, the stairs adjunct, and the portal pocket room. Each kind has a
 * fixed footprint (some width-dependent on {@link CarriageDims}, one with a
 * free size above a floor — see {@link #freeSizeAboveFloor()}) and a stable on-disk subdirectory
 * under {@code config/dungeontrain/user/} where its named templates live as
 * {@code <name>.nbt} (+ optional {@code <name>.variants.json} sidecar).
 *
 * <p>Mirrors {@link games.brennan.dungeontrain.train.CarriagePartKind} for
 * carriage parts; here the kinds are heterogeneous (different physical
 * structures) so the only shared method is {@link #dims} and the subdir
 * helpers — placement logic stays in the per-kind generators (
 * {@link games.brennan.dungeontrain.track.TrackGenerator},
 * {@link games.brennan.dungeontrain.tunnel.TunnelPlacer}).</p>
 *
 * <p>Disk layout (under {@code config/dungeontrain/user/}):
 * <ul>
 *   <li>{@link #TILE} — {@code tracks/<name>.nbt}</li>
 *   <li>{@link #TUNNEL_SECTION} — {@code tunnels/section/<name>.nbt}</li>
 *   <li>{@link #TUNNEL_PORTAL} — {@code tunnels/portal/<name>.nbt}</li>
 *   <li>{@link #PILLAR_TOP} / {@link #PILLAR_MIDDLE} / {@link #PILLAR_BOTTOM} —
 *       {@code pillars/<section>/<name>.nbt}</li>
 *   <li>{@link #ADJUNCT_STAIRS} — {@code pillars/adjunct_stairs/<name>.nbt}</li>
 *   <li>{@link #ADJUNCT_STAIRS_PLATFORM} — {@code pillars/adjunct_stairs_platform/<name>.nbt}</li>
 *   <li>{@link #PORTAL_ROOM} — {@code portals/room/<name>.nbt}</li>
 * </ul>
 *
 * <p>The seed used to deterministically pick a name for a given tile derives
 * from {@link #id()} (a stable string), not the enum ordinal — this means
 * adding a new kind in the middle of the enum doesn't re-roll variants on
 * existing worlds.</p>
 */
public enum TrackKind {
    TILE("tile", "tracks"),
    TUNNEL_SECTION("tunnel_section", "tunnels/section"),
    TUNNEL_PORTAL("tunnel_portal", "tunnels/portal"),
    PILLAR_TOP("pillar_top", "pillars/top"),
    PILLAR_MIDDLE("pillar_middle", "pillars/middle"),
    PILLAR_BOTTOM("pillar_bottom", "pillars/bottom"),
    ADJUNCT_STAIRS("adjunct_stairs", "pillars/adjunct_stairs"),
    ADJUNCT_STAIRS_ENTRANCE("adjunct_stairs_entrance", "pillars/adjunct_stairs_entrance"),
    PORTAL_ROOM("portal_room", "portals/room"),
    ADJUNCT_STAIRS_PLATFORM("adjunct_stairs_platform", "pillars/adjunct_stairs_platform");

    /**
     * Largest stairs platform an author may make: 32 along the track, 16 tall, 32 out from the line.
     *
     * <p>Bigger than a worldgen feature's write window (one chunk either side of the stairs' chunk):
     * the part of a platform that lands further away is stamped when that chunk is loaded, by
     * {@code StairsPlatformPending}.</p>
     */
    public static final Vec3i STAIRS_PLATFORM_MAX = new Vec3i(32, 16, 32);

    /** Smallest stairs platform an author may make: 3 along the track, 2 tall, 3 out. */
    public static final Vec3i STAIRS_PLATFORM_MIN = new Vec3i(3, 2, 3);

    /** The default ("built-in") variant name present even when the disk is empty. */
    public static final String DEFAULT_NAME = "default";

    /** Filename extension for NBT templates. */
    public static final String NBT_EXT = ".nbt";

    /** Filename suffix for the per-block variant sidecar. */
    public static final String VARIANTS_EXT = ".variants.json";

    /** Filename for the per-kind weights file living next to its templates. */
    public static final String WEIGHTS_FILE = "weights.json";

    /** Lowercase id, e.g. {@code "tile"}, used for seeding and command tokens. */
    private final String id;

    /**
     * Subdirectory under {@code config/dungeontrain/user/} (and the bundled
     * classpath under {@code /data/dungeontrain/}). May contain a slash to
     * nest under a kind-grouping folder (e.g. {@code "tunnels/section"}).
     */
    private final String subdir;

    TrackKind(String id, String subdir) {
        this.id = id;
        this.subdir = subdir;
    }

    public String id() {
        return id;
    }

    /**
     * Slug under a package's working folder, e.g. {@code "portals/room"}.
     * Resolve it against the <i>active</i> package via
     * {@link games.brennan.dungeontrain.editor.UserContentPaths#activeSubDir}
     * (writes) or
     * {@link games.brennan.dungeontrain.editor.UserContentPaths#findFile}
     * (reads) — never against a fixed {@code config/dungeontrain/user/} path,
     * or writes land in a folder gameplay isn't reading once a package is
     * active.
     */
    public String subdir() {
        return subdir;
    }

    /** {@code /data/dungeontrain/<subdir>/} classpath prefix (with trailing slash). */
    public String bundledResourcePrefix() {
        return "/data/dungeontrain/" + subdir + "/";
    }

    /** Source-tree write path used by dev-mode promote (relative to project root). */
    public String sourceRelativePath() {
        return "src/main/resources/data/dungeontrain/" + subdir;
    }

    /**
     * Footprint of one stamped instance of this kind. Tunnels and the stairs
     * adjunct have fixed dimensions; track tile and pillar sections scale on Z
     * with the world's {@link CarriageDims#width()}.
     */
    public Vec3i dims(CarriageDims worldDims) {
        return switch (this) {
            case TILE -> new Vec3i(TrackPlacer.TILE_LENGTH, TrackPlacer.HEIGHT, worldDims.width());
            case TUNNEL_SECTION, TUNNEL_PORTAL ->
                new Vec3i(TunnelPlacer.LENGTH, TunnelPlacer.HEIGHT, TunnelPlacer.WIDTH);
            case PILLAR_TOP -> new Vec3i(1, PillarSection.TOP.height(), worldDims.width());
            case PILLAR_MIDDLE -> new Vec3i(1, PillarSection.MIDDLE.height(), worldDims.width());
            case PILLAR_BOTTOM -> new Vec3i(1, PillarSection.BOTTOM.height(), worldDims.width());
            case ADJUNCT_STAIRS ->
                new Vec3i(PillarAdjunct.STAIRS.xSize(), PillarAdjunct.STAIRS.ySize(), PillarAdjunct.STAIRS.zSize());
            case ADJUNCT_STAIRS_ENTRANCE ->
                new Vec3i(PillarAdjunct.STAIRS_ENTRANCE.xSize(), PillarAdjunct.STAIRS_ENTRANCE.ySize(), PillarAdjunct.STAIRS_ENTRANCE.zSize());
            case PORTAL_ROOM -> PortalRoomLayout.builtInSize(worldDims);
            case ADJUNCT_STAIRS_PLATFORM ->
                new Vec3i(PillarAdjunct.STAIRS_PLATFORM.xSize(), PillarAdjunct.STAIRS_PLATFORM.ySize(), PillarAdjunct.STAIRS_PLATFORM.zSize());
        };
    }

    /**
     * Least size a template of a {@link #freeSizeAboveFloor()} kind may have, per axis; for every
     * other kind its exact {@link #dims}.
     *
     * <p>Not {@link #dims} for the portal room: that is the <b>built-in</b> room's footprint, a real
     * instance rather than a limit — {@code PortalRoomLayout.minSize} is what the corridor mouth needs
     * to stay sealed. The stairs platform's floor is {@link #STAIRS_PLATFORM_MIN}; its default footprint
     * ({@link #dims}) is just where a new one starts.</p>
     */
    public Vec3i minSize(CarriageDims worldDims) {
        return switch (this) {
            case PORTAL_ROOM -> PortalRoomLayout.minSize(worldDims);
            case ADJUNCT_STAIRS_PLATFORM -> STAIRS_PLATFORM_MIN;
            default -> dims(worldDims);
        };
    }

    /** Largest size a template of this kind may have, per axis; {@link #dims} for a fixed-size kind. */
    public Vec3i maxSize(CarriageDims worldDims) {
        return switch (this) {
            case PORTAL_ROOM -> new Vec3i(PortalRoomLayout.MAX_LENGTH,
                PortalRoomLayout.MAX_HEIGHT, PortalRoomLayout.MAX_WIDTH);
            case ADJUNCT_STAIRS_PLATFORM -> STAIRS_PLATFORM_MAX;
            default -> dims(worldDims);
        };
    }

    /** {@code size} clamped per axis into [{@link #minSize}, {@link #maxSize}]. */
    public Vec3i clampSize(Vec3i size, CarriageDims worldDims) {
        Vec3i lo = minSize(worldDims);
        Vec3i hi = maxSize(worldDims);
        return new Vec3i(
            Math.max(lo.getX(), Math.min(hi.getX(), size.getX())),
            Math.max(lo.getY(), Math.min(hi.getY(), size.getY())),
            Math.max(lo.getZ(), Math.min(hi.getZ(), size.getZ())));
    }

    /**
     * True when a template of this kind may be <b>larger</b> than {@link #dims} on any axis, which
     * is then treated as a floor rather than an exact size.
     *
     * <p>{@link #PORTAL_ROOM} and {@link #ADJUNCT_STAIRS_PLATFORM}. A portal room must be at least as wide and tall as the corridor
     * mouth that opens into it — smaller and the mouth's seal ring cannot close, leaving the twin
     * structure open to the surrounding rock — but there is no reason it cannot be bigger. Length
     * has no floor at all beyond legibility: it is the distance a player walks underneath, which is
     * exactly the dial the portal exists to turn.</p>
     *
     * <p>Everything downstream reads the real size off the loaded template
     * ({@code PortalStructure}, {@code PortalRoomSizes}) rather than off {@link #dims}, so a
     * larger-than-floor template is authored intent rather than a broken file.</p>
     */
    public boolean freeSizeAboveFloor() {
        return this == PORTAL_ROOM || this == ADJUNCT_STAIRS_PLATFORM;
    }

    /**
     * True when this kind has code-generated geometry to fall back on, so a variant with no stored
     * template is a working variant rather than an empty plot.
     *
     * <p>Only {@link #PORTAL_ROOM}. Every other kind ships a bundled {@code default.nbt}; the
     * portal room ships none on purpose, because its fallback is
     * {@code PortalCarriageBuilder.stampRoomBuiltIn} — which is what lets the editor open a
     * non-empty plot to author the first real room in. Anything that assumes "a variant means a
     * file exists" has to check this: duplicating {@code default} has nothing to copy.</p>
     */
    public boolean hasBuiltInFallback() {
        return this == PORTAL_ROOM;
    }

    /** Parse a lowercase id back to a kind, or {@code null} if unrecognised. */
    public static TrackKind fromId(String raw) {
        if (raw == null) return null;
        String key = raw.toLowerCase(Locale.ROOT);
        for (TrackKind k : values()) {
            if (k.id.equals(key)) return k;
        }
        return null;
    }
}
