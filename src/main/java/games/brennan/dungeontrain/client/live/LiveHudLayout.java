package games.brennan.dungeontrain.client.live;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Where each part of the streamer's status line goes, in GUI pixels: red dot, LIVE,
 * viewers, mic, then End Stream after death, with the mic hint on the line below. Pure, so the same
 * answer draws the HUD, catches its clicks, and can be checked for overlaps in a unit test with any
 * language's text.
 *
 * <p>In play the line sits at the top, level with the pinned box. When it would reach the name tag in the
 * top-middle, or the pinned box, the viewer number shortens first ("12,345" to "12k"), then the word LIVE
 * goes and the dot stands for it, then the eye (its number stays), then the level bars; if that is still
 * too wide for the tag, the line drops to just under it. With a screen open there is no tag, the mic
 * becomes a button, and the line keeps to the top. End Stream moves to a row of its own when the line has no room
 * for it. An X of -1 means that part is not shown.</p>
 */
record LiveHudLayout(int textY, int labelX, int viewersX, boolean fullNumber, boolean eye, int micX, int barsX, LiveHeadViewer.Box strip,
                     int hintY, @Nullable LiveHeadViewer.Box micButton, @Nullable LiveHeadViewer.Box endStream) {

    /** The strip reaches this far past the text. */
    static final int STRIP_PAD = 5;
    /**
     * The text's left edge and its top when nothing is in the way: the card keeps the same distance from
     * its corner mark as the pinned box's frame keeps from the one on the right.
     */
    static final int LEFT = LiveHeadViewer.EDGE - LiveHeadViewer.BORDER + STRIP_PAD;
    static final int TOP = LEFT;
    static final int STRIP_H = 17;
    /** The red dot, and the dot with its gap to the word LIVE. */
    static final int DOT = 7;
    static final int DOT_W = 11;
    /** Either side of a divider: after the part before it, and before the part after it. */
    static final int PART_GAP = 5;
    static final int DIVIDER_GAP = 6;
    /** The eye and its gap to the number. */
    static final int EYE_W = 14;
    static final int MIC_W = 7;
    /** The five level bars right of the mic, and the gap before them. */
    static final int BARS_W = 12;
    static final int MIC_BUTTON_W = 17;
    static final int BUTTON_H = STRIP_H;
    static final int END_PAD_X = 5;
    static final int BUTTON_GAP = 3;
    static final int HINT_LINE_H = 10;
    /** From the line's text down to the hint's. */
    static final int HINT_DROP = 13;
    /** Clear space kept between the strip and the pinned box, and between the strip and the name tag. */
    static final int CLEAR = 6;
    static final int CLEAR_OF_TAG = 3;
    /** A hint is never wrapped narrower than this. */
    static final int HINT_MIN_W = 70;

    /**
     * What the line has to hold. Widths are the font's.
     *
     * @param viewersW  the viewer number's width, or -1 while it is not known
     * @param shortViewersW  the same number's width when shortened ({@link #shortViewers}), or -1
     * @param mic       the stream has a mic track
     * @param bars      the mic's level bars are showing
     * @param screen    a screen is open: no name tag, and the mic is a button
     * @param endW      the End Stream label's width, or 0 for no button
     * @param tag       the name tag's footprint, or null for none
     * @param boxLeft   the left edge of the pinned box, or the screen's width when there is none
     */
    record Parts(int labelW, int viewersW, int shortViewersW, boolean mic, boolean bars, boolean screen,
                 int endW, @Nullable LivePillSlot.Bounds tag, int boxLeft) {}

    /** The parts a tight spot gives up: first the full number, then the word LIVE (the red dot stays), then the eye, then the level bars' room. */
    private record Look(boolean fullNumber, boolean label, boolean eye, boolean bars) {}

    private static final Look[] LOOKS = {new Look(true, true, true, true), new Look(false, true, true, true),
        new Look(false, false, true, true), new Look(false, false, false, true), new Look(false, false, false, false)};

    private static Look look(Parts p) {
        for (Look look : LOOKS) if (fits(p, look, limit(p))) return look;
        return LOOKS[LOOKS.length - 1];
    }

    /** The space before the part that comes first after the dot, or after LIVE when it shows. */
    private static int firstGap(Look look) {
        return look.label() ? PART_GAP + DIVIDER_GAP : DOT_W - DOT;
    }

    private static int numberWidth(Parts p, Look look) {
        return look.fullNumber() ? p.viewersW() : p.shortViewersW();
    }

    private static int textWidth(Parts p, Look look) {
        int w = look.label() ? DOT_W + p.labelW() : DOT;
        int gap = firstGap(look);
        if (p.viewersW() >= 0) {
            w += gap + (look.eye() ? EYE_W : 0) + numberWidth(p, look);
            gap = PART_GAP + DIVIDER_GAP;
        }
        if (p.mic() && !p.screen()) w += gap + MIC_W + (look.bars() ? BARS_W : 0);
        return w;
    }

    /** The line, with whatever follows it on its row, ends by {@code limit}. */
    private static boolean fits(Parts p, Look look, float limit) {
        return LEFT + textWidth(p, look) + STRIP_PAD <= limit;
    }

    /** True when the line at its smallest, and the mic hint under it, has room beside the name tag. Whether the bars show never moves it. */
    private static boolean besideTag(Parts p) {
        if (p.tag() == null || p.screen()) return false;
        int end = p.endW() > 0 ? BUTTON_GAP + p.endW() + 2 * END_PAD_X : 0;
        float room = p.tag().left() - CLEAR_OF_TAG - end;
        return fits(p, LOOKS[LOOKS.length - 1], room) && (!p.mic() || LEFT + HINT_MIN_W + STRIP_PAD <= room);
    }

    private static boolean drops(Parts p) {
        return p.tag() != null && !p.screen() && !besideTag(p);
    }

    /** How far right the line may reach: just short of the name tag when it sits beside it, else of the pinned box. */
    private static float limit(Parts p) {
        return besideTag(p) ? p.tag().left() - CLEAR_OF_TAG : p.boxLeft() - CLEAR;
    }

    /** The widest a hint line may be, so its card stays clear of whatever sits right of the line. */
    static int hintWidth(Parts p) {
        return Math.max(HINT_MIN_W, (int) limit(p) - STRIP_PAD - LEFT);
    }

    /** Places everything; {@code hintW} and {@code hintLines} are the wrapped hint's size (0 lines for none; never over a screen). */
    static LiveHudLayout of(Parts p, int hintW, int hintLines) {
        return of(p, hintW, hintLines, 0);
    }

    /** {@link #of(Parts, int, int)} with everything {@code topInset} lower ({@link LiveHudStyle#topInset}). */
    static LiveHudLayout of(Parts p, int hintW, int hintLines, int topInset) {
        int y = drops(p) ? p.tag().bottom() + LivePillSlot.GAP + STRIP_PAD
            : TOP + topInset;
        Look look = look(p);
        Look shown = new Look(look.fullNumber(), look.label(), look.eye(), look.bars() && p.bars());
        int labelX = look.label() ? LEFT + DOT_W : -1;
        int x = look.label() ? labelX + p.labelW() : LEFT + DOT;
        int gap = firstGap(look);
        int viewersX = -1;
        if (p.viewersW() >= 0) {
            viewersX = x + gap;
            x = viewersX + (look.eye() ? EYE_W : 0) + numberWidth(p, look);
            gap = PART_GAP + DIVIDER_GAP;
        }
        int top = y - STRIP_PAD;
        int left = LEFT - STRIP_PAD;
        int stripRight = LEFT + textWidth(p, shown) + STRIP_PAD;
        int right = stripRight;
        int micX = -1;
        LiveHeadViewer.Box micButton = null;
        if (p.mic() && p.screen()) {
            micButton = new LiveHeadViewer.Box(stripRight + BUTTON_GAP, top, MIC_BUTTON_W, BUTTON_H);
            right = micButton.x() + MIC_BUTTON_W;
        } else if (p.mic()) {
            micX = x + gap;
            right = LEFT + textWidth(p, look) + STRIP_PAD;
        }
        int hintY = y + HINT_DROP;
        LiveHeadViewer.Box strip = new LiveHeadViewer.Box(left, top,
            (hintLines > 0 ? Math.max(stripRight, LEFT + hintW + STRIP_PAD) : stripRight) - left,
            hintLines > 0 ? hintY + hintLines * HINT_LINE_H + 2 - top : STRIP_H);

        LiveHeadViewer.Box end = null;
        if (p.endW() > 0) {
            int w = p.endW() + 2 * END_PAD_X;
            boolean inline = hintLines == 0 && right + BUTTON_GAP + w <= limit(p);
            end = inline ? new LiveHeadViewer.Box(right + BUTTON_GAP, top, w, BUTTON_H)
                : new LiveHeadViewer.Box(left, top + strip.h() + BUTTON_GAP, w, BUTTON_H);
        }
        int barsX = shown.bars() && micX >= 0 ? micX + MIC_W + 3 : -1;
        return new LiveHudLayout(y, labelX, viewersX, look.fullNumber(), look.eye(), micX, barsX, strip, hintY, micButton, end);
    }

    /** "12", "1,204". */
    static String viewers(int count) {
        return String.format(Locale.ROOT, "%,d", count);
    }

    /** "12", "1.2k", "12k", "1.2m": for a tight spot, always rounded down. */
    static String shortViewers(int count) {
        if (count < 1_000) return viewers(count);
        return count < 1_000_000 ? shorten(count, 1_000, "k") : shorten(count, 1_000_000, "m");
    }

    private static String shorten(int count, int unit, String suffix) {
        int whole = count / unit;
        int tenth = count / (unit / 10) % 10;
        return whole < 10 && tenth > 0 ? whole + "." + tenth + suffix : whole + suffix;
    }
}
