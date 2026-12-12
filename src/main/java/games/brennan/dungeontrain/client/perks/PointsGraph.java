package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkRing;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * A row of blocks for points: {@code filled} solid, then {@code open} outlined, then {@code locked} dark.
 * A perk's graph ({@link #forPerk}) splits its levels as the star's ring does ({@link PerkRing}), read like
 * an odometer: gold stars at the left (one per fifty, solid once completed), then gold moons (one per five,
 * solid once completed), then blocks for the five being filled now and the next unlock. A class's graph is its active, unlocked and locked perks. The blocks
 * share the width the moons leave.
 *
 * <ul>
 *   <li>More than {@link #MAX_SEGMENTS} blocks: the first {@link #MAX_SEGMENTS} and a "+".</li>
 *   <li>{@link #MAX_SEGMENTS} or more filled, or blocks narrower than {@link #MIN_SEGMENT}: a progress
 *       bar (filled solid, open faint) with {@code filled/total} beside it.</li>
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
final class PointsGraph {

    static final int MAX_SEGMENTS = 20;
    static final int MIN_SEGMENT = 3;
    static final int GAP = 1, PLUS_W = 6;
    /** Space between moons, and after the last one. */
    static final int MOON_GAP = 2;
    /** A big moon's diameter against a small one's (the row height). */
    static final double BIG_MOON_SCALE = 1.6;
    private static final int LOCKED = 0x2A2F4A;

    enum Kind { FILLED, OPEN, LOCKED, PLUS }

    /**
     * How the graph lays out in a given width; pure, so tests can check the rules. {@code segments} counts
     * the blocks after the moons; {@code moonsW} is the width the moons take, their trailing gap included.
     */
    record Layout(boolean bar, int segments, int segmentWidth, boolean plus, int moonsW) {
        Layout(boolean bar, int segments, int segmentWidth, boolean plus) {
            this(bar, segments, segmentWidth, plus, 0);
        }
    }

    final int filled, open, locked, total;
    /** The perk's split into moons and ring, or null for a plain row (a class's perks). */
    private final PerkRing ring;

    /** {@code total} is the number after the slash when it draws as a bar. */
    PointsGraph(int filled, int open, int locked, int total) {
        this(filled, open, locked, total, null);
    }

    private PointsGraph(int filled, int open, int locked, int total, PerkRing ring) {
        this.filled = Math.max(0, filled);
        this.open = Math.max(0, open);
        this.locked = Math.max(0, locked);
        this.total = total;
        this.ring = ring;
    }

    /** A perk's graph: stars and moons for its fifties and fives, blocks for the five being filled and {@code next} locked ones. */
    static PointsGraph forPerk(int points, int level, int next) {
        return of(PerkRing.of(level, points), level, next);
    }

    /** The unlock screen's graph: the perk's unlock levels only ({@link PerkRing#ofUnlocks}). */
    static PointsGraph forUnlocks(int level, int next) {
        return of(PerkRing.ofUnlocks(level), level, next);
    }

    private static PointsGraph of(PerkRing r, int level, int next) {
        return new PointsGraph(r.ringPoints(), r.ringLevels() - r.ringPoints(), next, level, r);
    }

    int moonCount() {
        return ring == null ? 0 : ring.bigMoons() + ring.moons();
    }

    /** The width of the moons at row height {@code h}, their trailing gap included; 0 with none. */
    int moonsWidth(int h) {
        if (moonCount() == 0) return 0;
        int small = Math.max(3, h), big = (int) Math.round(small * BIG_MOON_SCALE);
        return ring.bigMoons() * (big + MOON_GAP) + ring.moons() * (small + MOON_GAP);
    }

    /** The width the graph wants with blocks {@code blockW} wide at row height {@code h}. */
    int naturalWidth(int blockW, int h) {
        int count = filled + open + locked, shown = Math.min(count, MAX_SEGMENTS);
        int blocks = shown == 0 ? 0 : shown * (blockW + GAP) - GAP + (count > shown ? PLUS_W + 1 : 0);
        return moonsWidth(h) + blocks;
    }

    Layout layout(int width) {
        return layout(width, 0);
    }

    /** As {@link #layout(int)}, with the moons sized for row height {@code h}. */
    Layout layout(int width, int h) {
        int count = filled + open + locked;
        int moonsW = moonsWidth(h);
        if (filled >= MAX_SEGMENTS || count == 0) return new Layout(count > 0 && moonsW == 0, 0, 0, false, moonsW);
        boolean plus = count > MAX_SEGMENTS;
        int shown = Math.min(count, MAX_SEGMENTS);
        int room = width - moonsW - (plus ? PLUS_W + GAP : 0) - (shown - 1) * GAP;
        int w = room / shown;
        if (w < MIN_SEGMENT) return moonsW > 0 ? new Layout(false, shown, MIN_SEGMENT, plus, moonsW)
            : new Layout(true, 0, 0, false);
        return new Layout(false, shown, w, plus, moonsW);
    }

    /** What block {@code dx} px from the graph's left edge falls on, or null (a gap, past the end, or a bar). */
    Kind at(int width, double dx) {
        return at(width, 0, dx);
    }

    Kind at(int width, int h, double dx) {
        int i = indexAt(width, h, dx);
        if (i < 0) return null;
        int moons = moonCount();
        if (i < moons) return moonFill(i) >= 1.0 ? Kind.FILLED : Kind.OPEN;
        int b = i - moons;
        return b == layout(width, h).segments() ? Kind.PLUS : kind(b);
    }

    int indexAt(int width, double dx) {
        return indexAt(width, 0, dx);
    }

    /**
     * The item under {@code dx}: moons first ({@code 0..moonCount()-1}), then the blocks (the "+" is one
     * past the last block), or -1.
     */
    int indexAt(int width, int h, double dx) {
        Layout l = layout(width, h);
        if (l.bar() || dx < 0) return -1;
        int moons = moonCount();
        if (dx < l.moonsW()) {
            double x = 0;
            for (int k = 0; k < moons; k++) {
                int d = moonDiameter(k, h);
                if (dx < x + d) return k;
                x += d + MOON_GAP;
                if (dx < x) return -1;
            }
            return -1;
        }
        double bx = dx - l.moonsW();
        int pitch = l.segmentWidth() + GAP;
        int i = (int) (bx / pitch);
        if (i < l.segments()) return bx - i * pitch < l.segmentWidth() ? moons + i : -1;
        return l.plus() && bx < l.segments() * pitch + PLUS_W ? moons + l.segments() : -1;
    }

    /**
     * The perk's points if item {@code i} were the last one filled, read like the odometer it is: a star's
     * fifties; a moon's fives on top of the full stars; a block's level on top of the full stars and moons.
     */
    int pointsAt(int i) {
        int moons = moonCount();
        if (ring == null) return i + 1;
        int big = ring.bigMoons();
        int stars = PerkRing.BIG * ring.bigFull();
        int done;
        if (i < big) done = PerkRing.BIG * (i + 1);
        else if (i < moons) done = stars + PerkRing.LOOP * (i - big + 1);
        else done = stars + PerkRing.LOOP * ring.moonsFull() + (i - moons + 1);
        return Math.min(total, done);
    }

    /** Is item {@code i} a block or moon that holds (or can hold) a point, not the next unlock or the "+"? */
    boolean holdsPoints(int width, int h, int i) {
        int moons = moonCount();
        return i >= 0 && (i < moons || i - moons < Math.min(layout(width, h).segments(), filled + open));
    }

    private double moonFill(int k) {
        int big = ring.bigMoons();
        return k < big ? ring.bigFill(k) / (double) PerkRing.BIG : ring.moonFill(k - big) / (double) PerkRing.LOOP;
    }

    private int moonDiameter(int k, int h) {
        int small = Math.max(3, h);
        return k < ring.bigMoons() ? (int) Math.round(small * BIG_MOON_SCALE) : small;
    }

    private Kind kind(int i) {
        return i < filled ? Kind.FILLED : i < filled + open ? Kind.OPEN : Kind.LOCKED;
    }

    /**
     * Draw at {@code (x, y)}, {@code width} by {@code height}. {@code hovered} is the item under the
     * mouse to light up ({@link #indexAt}), or -1. A bar's {@code filled/total} uses {@code textScale}.
     */
    void render(GuiGraphics g, Font font, int x, int y, int width, int height, int colour, double alpha,
                int hovered, float textScale) {
        int a = (int) (alpha * 255);
        int on = (a << 24) | (colour & 0xFFFFFF);
        int dark = ((int) (a * 0.9) << 24) | LOCKED;
        Layout l = layout(width, height);
        if (l.bar()) {
            renderBar(g, font, x, y, width, height, colour, alpha, dark, textScale);
            return;
        }
        renderMoons(g, x, y, height, alpha, hovered);
        int moons = moonCount();
        int bx = x + l.moonsW();
        int pitch = l.segmentWidth() + GAP;
        for (int i = 0; i < l.segments(); i++) {
            int sx = bx + i * pitch, w = l.segmentWidth();
            Kind k = kind(i);
            if (k == Kind.FILLED) g.fill(sx, y, sx + w, y + height, on);
            else if (k == Kind.OPEN) g.renderOutline(sx, y, w, height, on);
            else g.fill(sx, y, sx + w, y + height, dark);
            if (moons + i == hovered) g.renderOutline(sx - 1, y - 1, w + 2, height + 2, (a << 24) | 0xFFFFFF);
        }
        if (l.plus()) {
            int px = bx + l.segments() * pitch + 1, mid = y + height / 2;
            g.fill(px, mid, px + 5, mid + 1, on);
            g.fill(px + 2, mid - 2, px + 3, mid + 3, on);
        }
    }

    /** The stars (fifties) and moons, gold like the star's: solid when completed, an outline until then. */
    private void renderMoons(GuiGraphics g, int x, int y, int height, double alpha, int hovered) {
        int moons = moonCount();
        if (moons == 0) return;
        int gold = SkyDraw.withAlpha(SkyPalette.GOLD, alpha);
        double cy = y + height / 2.0, mx = x;
        for (int k = 0; k < moons; k++) {
            double d = moonDiameter(k, height), r = d / 2.0, cx = mx + r;
            double part = moonFill(k);
            if (k < ring.bigMoons()) {
                // a full fifty is a star, not a moon
                double sr = r * SkyPalette.FIFTY_STAR_REACH;
                if (part >= 1.0) SkyDraw.star(g, cx, cy, sr, gold);
                else {
                    SkyDraw.starOutline(g, cx, cy, sr, 1.0, gold);
                    if (part > 0) SkyDraw.starFromBottom(g, cx, cy, sr, part, gold);
                }
            } else if (part >= 1.0) SkyDraw.disc(g, cx, cy, r, gold);
            else {
                SkyDraw.ring(g, cx, cy, r - 0.5, 1.0, gold);
                if (part > 0) SkyDraw.discFromBottom(g, cx, cy, r, part, gold);
            }
            if (k == hovered) SkyDraw.ring(g, cx, cy, r + 1.0, 1.0, SkyDraw.withAlpha(0xFFFFFFFF, alpha));
            mx += d + MOON_GAP;
        }
    }

    private void renderBar(GuiGraphics g, Font font, int x, int y, int width, int height, int colour, double alpha,
                           int dark, float textScale) {
        String label = filled + "/" + total;
        int textW = (int) Math.ceil(font.width(label) * textScale) + 3;
        int barW = Math.max(4, width - textW);
        int count = Math.max(1, filled + open + locked);
        g.fill(x, y, x + barW, y + height, dark);
        int openEnd = x + (int) Math.round(barW * (filled + open) / (double) count);
        int fillEnd = x + (int) Math.round(barW * filled / (double) count);
        g.fill(x, y, openEnd, y + height, SkyDraw.withAlpha(colour, 0.35 * alpha));
        g.fill(x, y, fillEnd, y + height, SkyDraw.withAlpha(colour, alpha));
        g.pose().pushPose();
        g.pose().translate(x + barW + 3, y + (height - font.lineHeight * textScale) / 2.0 + textScale, 0);
        g.pose().scale(textScale, textScale, 1F);
        g.drawString(font, label, 0, 0, SkyDraw.withAlpha(SkyPalette.FG, alpha), false);
        g.pose().popPose();
    }
}
