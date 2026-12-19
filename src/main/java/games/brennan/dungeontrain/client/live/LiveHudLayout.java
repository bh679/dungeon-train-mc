package games.brennan.dungeontrain.client.live;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Where each part of the streamer's status line goes, in GUI pixels: red dot, LIVE, running time,
 * viewers, mic, then End Stream after death, with the mic hint on the line below. Pure, so the same
 * answer draws the HUD, catches its clicks, and can be checked for overlaps in a unit test with any
 * language's text.
 *
 * <p>In play the line sits at the top, level with the pinned box; when it would reach the name tag in
 * the top-middle it drops to just under the tag. With a screen open there is no tag, the mic becomes a
 * button, and the line keeps to the top. End Stream moves to a row of its own when the line has no room
 * for it. Where the pinned box leaves too little width (a small window, a long "LIVE"), the level bars go
 * first, then the running time. An X of -1 means that part is not shown.</p>
 */
record LiveHudLayout(int textY, int labelX, int timeX, int viewersX, int micX, int barsX, LiveHeadViewer.Box strip,
                     int hintY, @Nullable LiveHeadViewer.Box micButton, @Nullable LiveHeadViewer.Box endStream) {

    /** The text's left edge and its top when nothing is in the way. */
    static final int LEFT = 16;
    static final int TOP = 16;
    /** The strip reaches this far past the text. */
    static final int STRIP_PAD = 5;
    static final int STRIP_H = 17;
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
    /** Clear space kept between the strip and the name tag or the pinned box. */
    static final int CLEAR = 6;
    /** A hint is never wrapped narrower than this. */
    static final int HINT_MIN_W = 80;

    /**
     * What the line has to hold. Widths are the font's.
     *
     * @param viewersW  the viewer number's width, or -1 while it is not known
     * @param mic       the stream has a mic track
     * @param bars      the mic's level bars are showing
     * @param screen    a screen is open: no name tag, and the mic is a button
     * @param endW      the End Stream label's width, or 0 for no button
     * @param tag       the name tag's footprint, or null for none
     * @param boxLeft   the left edge of the pinned box, or the screen's width when there is none
     */
    record Parts(int labelW, int timeW, int viewersW, boolean mic, boolean bars, boolean screen, int endW,
                 @Nullable LivePillSlot.Bounds tag, int boxLeft) {}

    /** The line's width, with or without the parts a narrow screen gives up. */
    private static int textWidth(Parts p, boolean time, boolean bars) {
        int w = DOT_W + p.labelW() + (time ? PART_GAP + DIVIDER_GAP + p.timeW() : 0);
        if (p.viewersW() >= 0) w += PART_GAP + DIVIDER_GAP + EYE_W + p.viewersW();
        if (p.mic() && !p.screen()) w += PART_GAP + DIVIDER_GAP + MIC_W + (bars ? BARS_W : 0);
        return w;
    }

    /** The line, with whatever follows it on its row, ends clear of {@code limit}. */
    private static boolean fits(Parts p, boolean time, boolean bars, float limit) {
        return LEFT + textWidth(p, time, bars) + STRIP_PAD + CLEAR <= limit;
    }

    private static boolean timeFits(Parts p) {
        return fits(p, true, false, p.boxLeft());
    }

    /** True when the line, without its bars, has room beside the name tag. Never counts the bars, so their coming and going never moves it. */
    private static boolean besideTag(Parts p) {
        if (p.tag() == null || p.screen()) return false;
        int end = p.endW() > 0 ? BUTTON_GAP + p.endW() + 2 * END_PAD_X : 0;
        return fits(p, timeFits(p), false, p.tag().left() - end);
    }

    private static boolean drops(Parts p) {
        return p.tag() != null && !p.screen() && !besideTag(p);
    }

    /** What the line must stay left of: the name tag when it sits beside it, else the pinned box. */
    private static float limit(Parts p) {
        return besideTag(p) ? p.tag().left() : p.boxLeft();
    }

    /** The widest a hint line may be, so its card stays clear of whatever sits right of the line. */
    static int hintWidth(Parts p) {
        return Math.max(HINT_MIN_W, (int) limit(p) - CLEAR - STRIP_PAD - LEFT);
    }

    /** Places everything; {@code hintW} and {@code hintLines} are the wrapped hint's size (0 lines for none; never over a screen). */
    static LiveHudLayout of(Parts p, int hintW, int hintLines) {
        return of(p, hintW, hintLines, 0);
    }

    /** {@link #of(Parts, int, int)} with everything {@code topInset} lower ({@link LiveHudStyle#topInset}). */
    static LiveHudLayout of(Parts p, int hintW, int hintLines, int topInset) {
        int y = drops(p) ? p.tag().bottom() + LivePillSlot.GAP + STRIP_PAD
            : TOP + topInset;
        int labelX = LEFT + DOT_W;
        boolean time = timeFits(p);
        boolean roomForBars = time && fits(p, time, true, limit(p));
        boolean bars = p.bars() && roomForBars;
        int x = labelX + p.labelW();
        int timeX = -1;
        if (time) {
            timeX = x + PART_GAP + DIVIDER_GAP;
            x = timeX + p.timeW();
        }
        int viewersX = -1;
        if (p.viewersW() >= 0) {
            viewersX = x + PART_GAP + DIVIDER_GAP;
            x = viewersX + EYE_W + p.viewersW();
        }
        int top = y - STRIP_PAD;
        int left = LEFT - STRIP_PAD;
        int stripRight = LEFT + textWidth(p, time, bars) + STRIP_PAD;
        int right = stripRight;
        int micX = -1;
        LiveHeadViewer.Box micButton = null;
        if (p.mic() && p.screen()) {
            micButton = new LiveHeadViewer.Box(stripRight + BUTTON_GAP, top, MIC_BUTTON_W, BUTTON_H);
            right = micButton.x() + MIC_BUTTON_W;
        } else if (p.mic()) {
            micX = x + PART_GAP + DIVIDER_GAP;
            right = LEFT + textWidth(p, time, roomForBars) + STRIP_PAD;
        }
        int hintY = y + HINT_DROP;
        LiveHeadViewer.Box strip = new LiveHeadViewer.Box(left, top,
            (hintLines > 0 ? Math.max(stripRight, LEFT + hintW + STRIP_PAD) : stripRight) - left,
            hintLines > 0 ? hintY + hintLines * HINT_LINE_H + 2 - top : STRIP_H);

        LiveHeadViewer.Box end = null;
        if (p.endW() > 0) {
            int w = p.endW() + 2 * END_PAD_X;
            boolean inline = hintLines == 0 && right + BUTTON_GAP + w + CLEAR <= limit(p);
            end = inline ? new LiveHeadViewer.Box(right + BUTTON_GAP, top, w, BUTTON_H)
                : new LiveHeadViewer.Box(left, top + strip.h() + BUTTON_GAP, w, BUTTON_H);
        }
        int barsX = bars && micX >= 0 ? micX + MIC_W + 3 : -1;
        return new LiveHudLayout(y, labelX, timeX, viewersX, micX, barsX, strip, hintY, micButton, end);
    }

    /** "0:03", "14:52", and from an hour on "2:05:33". */
    static String time(long elapsedMs) {
        long s = Math.max(0, elapsedMs) / 1000;
        return s < 3600 ? String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
            : String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }

    /** "12", "1,204". */
    static String viewers(int count) {
        return String.format(Locale.ROOT, "%,d", count);
    }
}
