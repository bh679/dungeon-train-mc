package games.brennan.dungeontrain.track;

import games.brennan.dungeontrain.template.TemplateKind;
import games.brennan.dungeontrain.template.TemplateType;

import java.util.Locale;

/**
 * A decoration attached to a bridge-pillar column — distinct from
 * {@link PillarSection}, which covers the three tiles of the pillar column
 * itself (TOP / MIDDLE / BOTTOM stacked 1×H×W slabs).
 *
 * <p>Adjuncts have an arbitrary {@code x×y×z} footprint and are placed
 * <em>alongside</em> the pillar, outside the track corridor. The sole member
 * today is {@link #STAIRS}, a 3×8×3 prism placed roughly once every
 * {@code TrackGenerator.MIN_STAIRS_SPACING} blocks of X — a seed-phased anchor
 * grid, snapped to the nearest pillar in the anchor's chunk — with the side
 * alternating per anchor slot so the staircase always leads "outward" from the
 * track. (It read "every second pillar" for a long time; that has not been true
 * since the anchor grid landed.)</p>
 *
 * <p>Adjunct templates live in the same {@code pillars/} NBT directory as
 * sections but with an {@code adjunct_} filename prefix so the same
 * three-tier store (config → bundled → fallback) applies without risk of
 * cross-registering an adjunct as a section.</p>
 */
public enum PillarAdjunct implements TemplateType {
    STAIRS(3, 8, 3, TemplateKind.STAIRS),
    /** Above-ground entrance/pavilion stamped over a down-stairs shaft top. */
    STAIRS_ENTRANCE(5, 8, 5, TemplateKind.STAIRS_ENTRANCE),
    /**
     * Platform at the track end of a staircase: the deck-level top of a pillar staircase and the
     * tunnel-level bottom of a down-stairs shaft. 7 along the track × 4 tall × 3 out is the
     * <b>floor</b>: authors may make one bigger (see {@code TrackKind#freeSizeAboveFloor}), so the
     * real size of a placed platform is always read off its template, never off these numbers.
     */
    STAIRS_PLATFORM(7, 4, 3, TemplateKind.STAIRS_PLATFORM);

    private final int xSize;
    private final int ySize;
    private final int zSize;
    private final TemplateKind kind;

    PillarAdjunct(int xSize, int ySize, int zSize, TemplateKind kind) {
        this.xSize = xSize;
        this.ySize = ySize;
        this.zSize = zSize;
        this.kind = kind;
    }

    /** Extent along the X axis (along the direction of track travel). */
    public int xSize() {
        return xSize;
    }

    /** Extent along the Y axis (vertical). */
    public int ySize() {
        return ySize;
    }

    /** Extent along the Z axis (outward from the track corridor). */
    public int zSize() {
        return zSize;
    }

    /**
     * Filename stem for this adjunct's NBT file — {@code stairs}. Combined
     * with the {@code adjunct_} prefix by {@code PillarTemplateStore} to
     * keep adjuncts namespaced from section files in the same directory.
     */
    @Override
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    @Override
    public TemplateKind kind() {
        return kind;
    }
}
