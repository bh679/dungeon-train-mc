package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.logo.LogoRingRenderer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.Mth;

import java.util.List;

/**
 * Shared visual language for {@link CinematicLoadingScreen} and the themed
 * {@code LevelLoadingScreenThemeMixin} first screen, so the two read as one
 * continuous loading sequence rather than two unrelated screens.
 *
 * <p>Everything here is drawn procedurally with {@link GuiGraphics} — no
 * texture assets — matching the rest of the mod's custom screens
 * ({@code NarrativeDeathScreen}, {@code CinematicLoadingScreen}).</p>
 */
public final class LoadingScreenTheme {

    private static final int BG_TOP = 0xFF0B0A14;       // near-black blue/purple
    private static final int BG_BOTTOM = 0xFF141222;    // slightly lighter — subtle depth gradient
    public static final int TITLE_TEAL = 0xFF5BC8C2;
    public static final int PCT = 0xFF7E828E;
    public static final int TIP_LABEL = 0xFF6E7280;
    public static final int TIP_TEXT = 0xFF9A9EAC;
    /** The changelog's arrows while it plays: there, but quieter than the text. */
    public static final int DIM_ARROW = 0xFF4A4D58;

    // Death-screen train palette (matches NarrativeDeathScreen.drawTrain).
    private static final int RAIL = 0xFF43454E;
    private static final int TIE = 0xFF2B2C33;
    private static final int CAR_BODY = 0xFF33353E;
    private static final int CAR_ROOF = 0xFFFF5555;
    private static final int CAR_WINDOW = 0xFF14151A;
    private static final int INF = 0xFF5A5C66;
    private static final int SMOKE = 0x30C9CCD6;
    /** Fade-tail carriages ahead of the front car — decreasing alpha. */
    private static final int[] FADE_TAIL = { 0x8033353E, 0x4D2B2C33, 0x2624252B };

    // Carriage geometry.
    private static final int CAR_W = 20;
    private static final int CAR_H = 13;
    private static final int SPACING = 24;   // car width + coupling gap
    public static final int MAX_RAIL_W = 300;
    private static final int INF_RESERVE = 18; // room at the right end for the ∞ glyph
    private static final int TIE_SPACING = 8;

    /**
     * Smallest alpha byte text may be drawn with. {@code Font.adjustColor} treats anything under
     * this as "no alpha given" and forces the colour opaque, so a fading string must be dropped
     * rather than drawn once it gets this faint.
     */
    private static final int TEXT_ALPHA_FLOOR = 4;

    /** The logo bar's centre sits this far above the rail line the old train stood on. */
    private static final float LOGO_BAR_LIFT = 6f;

    /** Width the story/status line wraps at, shared by every screen that shows one. */
    public static final int TIP_MAX_WIDTH = 260;

    private LoadingScreenTheme() {}

    /**
     * The whole loading panel — background, title, filling train, percentage and story line — laid
     * out identically on every screen of the join sequence ({@link WorldOpenLoadingScreen},
     * {@code ProgressScreenThemeMixin}, {@code LevelLoadingScreenThemeMixin}), which is the point:
     * the sequence has to read as one screen that never moves, not four that happen to agree.
     *
     * @param alpha 0..1 opacity for the panel as a whole, driven by {@link JoinIntroFade} while
     *              the panel is rising over the menu panorama; 1 once it owns the frame.
     */
    public static void drawPanel(GuiGraphics g, Font font, int width, int height,
                                 double progress, long animNanos, float alpha) {
        float a = Mth.clamp(alpha, 0.0f, 1.0f);
        if (a <= 0.0f) return;

        fillBackground(g, width, height, a);

        int cx = width / 2;
        int cy = height / 2;
        int railW = Math.min(MAX_RAIL_W, width - 80);
        int railLeft = cx - railW / 2;
        int railY = cy + 8;

        float finish = LogoRingRenderer.get().barFinish(); // the train's loop runs through the title
        drawTitle(g, font, Component.translatable("gui.dungeontrain.loading.title"), cx, cy - 30, a * (1f - finish));
        drawFillingTrain(g, font, railLeft, railW, railY, progress, animNanos, a);
        drawPercent(g, font, progress, cx, cy + 34, a * (1f - finish));
        drawStoryLine(g, font, cx, cy + 52, TIP_MAX_WIDTH, a);
    }

    /** Opaque gradient fill replacing the vanilla world blur/grid — never a flash of vanilla UI. */
    public static void fillBackground(GuiGraphics g, int width, int height) {
        g.fillGradient(0, 0, width, height, BG_TOP, BG_BOTTOM);
    }

    /**
     * The same gradient at {@code alpha} (0..1) of its own opacity, for fading the panel away
     * over the live world once loading is done. At 1.0 this is identical to
     * {@link #fillBackground(GuiGraphics, int, int)}; at 0.0 it draws nothing.
     */
    public static void fillBackground(GuiGraphics g, int width, int height, float alpha) {
        float a = Mth.clamp(alpha, 0.0f, 1.0f);
        if (a <= 0.0f) return;
        g.fillGradient(0, 0, width, height, scaleAlpha(BG_TOP, a), scaleAlpha(BG_BOTTOM, a));
    }

    /** ARGB colour with its alpha channel multiplied by {@code factor}. */
    public static int scaleAlpha(int argb, float factor) {
        int a = Math.round(((argb >>> 24) & 0xFF) * Mth.clamp(factor, 0.0f, 1.0f));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    public static void drawTitle(GuiGraphics g, Font font, Component title, int cx, int cy) {
        g.drawCenteredString(font, title, cx, cy, TITLE_TEAL);
    }

    /**
     * The title at {@code alpha} (0..1) of its own opacity, for fading it away over the world.
     *
     * <p>Dropped entirely below {@link #TEXT_ALPHA_FLOOR}: {@code Font.adjustColor} forces a
     * colour whose alpha byte is under 4 back to fully opaque, so the last frames of a text fade
     * would otherwise pop back to solid.</p>
     */
    public static void drawTitle(GuiGraphics g, Font font, Component title, int cx, int cy, float alpha) {
        int color = scaleAlpha(TITLE_TEAL, alpha);
        if (!textVisible(color)) return;
        g.drawCenteredString(font, title, cx, cy, color);
    }

    /**
     * True once {@link #drawPercent} would read "100%" — the point the loading sequence is done
     * from the player's side (the bar itself is deliberately capped just under 1.0 by
     * {@link LoadingSequenceProgress#reportGate}, so a {@code >= 1.0} test would never fire).
     * Screens use it to swap "Preparing your journey…" for "All Aboard!" on exactly the frame
     * the percentage tips over.
     */
    public static boolean readsComplete(double progress) {
        return Math.round(Mth.clamp(progress, 0.0, 1.0) * 100.0) >= 100L;
    }

    public static void drawPercent(GuiGraphics g, Font font, double progress, int cx, int cy) {
        drawPercent(g, font, progress, cx, cy, 1.0f);
    }

    /**
     * The percentage at {@code alpha} (0..1) of its own opacity, so it fades in with the rest of
     * the panel. Dropped below {@link #TEXT_ALPHA_FLOOR}, per the {@code Font.adjustColor} trap.
     */
    public static void drawPercent(GuiGraphics g, Font font, double progress, int cx, int cy, float alpha) {
        int color = scaleAlpha(PCT, alpha);
        if (!textVisible(color)) return;
        String pct = (int) Math.round(Mth.clamp(progress, 0.0, 1.0) * 100.0) + "%";
        g.drawCenteredString(font, pct, cx, cy, color);
    }

    /**
     * The story slot every loading screen shares: {@link LoadingStories#currentLine()}, with the
     * changelog's small counter above it when the changelog has the line.
     */
    public static void drawStoryLine(GuiGraphics g, Font font, int cx, int y, int maxWidth, float alpha) {
        java.util.Optional<games.brennan.dungeontrain.client.loadingnews.LoadingChangelog.Shown> shown =
                games.brennan.dungeontrain.client.loadingnews.LoadingChangelog.current();
        if (shown.isEmpty()) {
            games.brennan.dungeontrain.client.loadingnews.ChangelogNav.clear();
            Component story = LoadingStories.currentLine();
            drawTip(g, font, story, cx, y, maxWidth, alpha);
            games.brennan.dungeontrain.client.loadingnews.SpeedHover.draw(g, font, cx, y,
                    y + textHeight(font, story, maxWidth), maxWidth, alpha);
            return;
        }
        int labelColor = scaleAlpha(TIP_LABEL, alpha);
        if (textVisible(labelColor)) {
            g.drawCenteredString(font, shown.get().header(), cx, y, labelColor);
        }
        int top = y;
        y += font.lineHeight + 4;
        Component line = shown.get().line();
        drawTip(g, font, line, cx, y, maxWidth, alpha);
        int height = textHeight(font, line, maxWidth);
        games.brennan.dungeontrain.client.loadingnews.ChangelogNav.draw(g, cx, y, maxWidth,
                height, shown.get().paused(),
                scaleAlpha(DIM_ARROW, alpha), scaleAlpha(TIP_TEXT, alpha));
        if (shown.get().paused()) {
            games.brennan.dungeontrain.client.loadingnews.SpeedHover.hide();
        } else {
            games.brennan.dungeontrain.client.loadingnews.SpeedHover.draw(g, font, cx, top, y + height, maxWidth, alpha);
        }
    }

    /** How tall {@link #drawTip} draws {@code tip}. */
    private static int textHeight(Font font, Component tip, int maxWidth) {
        return font.getSplitter().splitLines(tip, maxWidth, tip.getStyle()).size() * (font.lineHeight + 2);
    }

    /**
     * A dim, centred, word-wrapped status/story line. Used for both the rotating
     * {@link LoadingStories} line and, on the first screen, the live
     * {@code BootstrapProgress} phase label.
     */
    public static void drawTip(GuiGraphics g, Font font, Component tip, int cx, int y, int maxWidth) {
        drawTip(g, font, tip, cx, y, maxWidth, 1.0f);
    }

    /**
     * The same line at {@code alpha} (0..1) of its own opacity. Dropped below
     * {@link #TEXT_ALPHA_FLOOR}, per the {@code Font.adjustColor} trap.
     */
    public static void drawTip(GuiGraphics g, Font font, Component tip, int cx, int y, int maxWidth, float alpha) {
        int color = scaleAlpha(TIP_TEXT, alpha);
        if (!textVisible(color)) return;
        List<FormattedText> lines = font.getSplitter().splitLines(tip, maxWidth, tip.getStyle());
        int lineY = y;
        for (FormattedText line : lines) {
            g.drawCenteredString(font, Component.literal(line.getString()), cx, lineY, color);
            lineY += font.lineHeight + 2;
        }
    }

    /**
     * The train completing itself: solid carriages fill the rail left→right in
     * proportion to {@code progress}, a fade tail runs ahead of the front car
     * until the rail is full, drifting smoke rises off the lead carriage, and a
     * gently pulsing {@code ∞} closes the line.
     */
    public static void drawFillingTrain(GuiGraphics g, Font font, int railLeft, int railW, int railY, double progress, long animNanos) {
        drawFillingTrain(g, font, railLeft, railW, railY, progress, animNanos, 1.0f);
    }

    /**
     * The same graphic at {@code alpha} (0..1) of its own opacity, for fading the whole train
     * away as the panel dissolves into the world. At 1.0 it is identical to the opaque call.
     *
     * <p>Normally this is the logo itself unrolled into a line of carriages
     * ({@link LogoRingRenderer#drawBar}), its front growing with the progress; the flat train
     * below only draws where the logo can't (its shader missing, or its cracks still building).</p>
     */
    public static void drawFillingTrain(GuiGraphics g, Font font, int railLeft, int railW, int railY, double progress, long animNanos, float alpha) {
        float a = Mth.clamp(alpha, 0.0f, 1.0f);
        if (a <= 0.0f) return;
        if (LogoRingRenderer.get().drawBar(g, railLeft, railY - LOGO_BAR_LIFT, railW, progress, a)) return;
        int railRight = railLeft + railW;
        int startX = railLeft + 2;
        int slots = Math.max(1, (railW - INF_RESERVE) / SPACING);
        int solid = (int) Math.round(Mth.clamp(progress, 0.0, 1.0) * slots);
        if (solid > slots) solid = slots;

        // Rail + ties.
        g.fill(railLeft, railY, railRight, railY + 2, scaleAlpha(RAIL, a));
        for (int x = railLeft; x < railRight; x += TIE_SPACING) {
            g.fill(x, railY + 2, x + 2, railY + 4, scaleAlpha(TIE, a));
        }

        // Solid carriages.
        for (int i = 0; i < solid; i++) {
            drawCarriage(g, startX + i * SPACING, railY, a);
        }

        // Smoke drifting off the lead carriage, and fade tail ahead of it — only
        // while the rail isn't full yet.
        if (solid < slots) {
            int leadX = startX + Math.max(0, solid - 1) * SPACING;
            drawSmoke(g, leadX + CAR_W / 2, railY - CAR_H, animNanos, a);

            int fadeX = startX + solid * SPACING;
            for (int j = 0; j < FADE_TAIL.length; j++) {
                int cxp = fadeX + j * SPACING;
                if (cxp + CAR_W > railRight - INF_RESERVE) break;
                int fh = CAR_H - j * 3;
                if (fh < 5) fh = 5;
                g.fill(cxp, railY - fh, cxp + CAR_W, railY, scaleAlpha(FADE_TAIL[j], a));
            }
        }

        // ∞ terminus — the line runs on forever. Gentle alpha pulse.
        double pulse = 0.55 + 0.45 * (0.5 + 0.5 * Math.sin(animNanos / 6.0e8));
        int infColor = scaleAlpha((INF & 0x00FFFFFF) | ((int) (0xFF * pulse) << 24), a);
        if (textVisible(infColor)) {
            g.drawString(font, "∞", railRight - INF_RESERVE + 4, railY - 8, infColor, false);
        }
    }

    /** A single carriage: dark body, red roof stripe, two windows — all at {@code alpha}. */
    private static void drawCarriage(GuiGraphics g, int x, int railY, float alpha) {
        int top = railY - CAR_H;
        g.fill(x, top, x + CAR_W, railY, scaleAlpha(CAR_BODY, alpha));
        g.fill(x, top, x + CAR_W, top + 2, scaleAlpha(CAR_ROOF, alpha));
        g.fill(x + 3, top + 4, x + 7, top + 8, scaleAlpha(CAR_WINDOW, alpha));
        g.fill(x + 11, top + 4, x + 15, top + 8, scaleAlpha(CAR_WINDOW, alpha));
    }

    /** True while {@code argb} still carries enough alpha for {@code Font} to honour it. */
    private static boolean textVisible(int argb) {
        return ((argb >>> 24) & 0xFF) >= TEXT_ALPHA_FLOOR;
    }

    /** Three soft puffs drifting up and to the right off the lead carriage, looping over time. */
    private static void drawSmoke(GuiGraphics g, int baseX, int baseY, long animNanos, float alpha) {
        double t = (animNanos / 1.0e9) % 3.0; // 3s loop
        for (int i = 0; i < 3; i++) {
            double phase = (t + i * 1.0) % 3.0;
            double life = phase / 3.0; // 0..1
            int size = 2 + (int) Math.round(life * 3);
            int x = baseX + (int) Math.round(life * 10);
            int y = baseY - (int) Math.round(life * 14);
            int puff = (int) Math.round((1.0 - life) * 0x30);
            int color = scaleAlpha((SMOKE & 0x00FFFFFF) | (puff << 24), alpha);
            g.fill(x, y, x + size, y + size, color);
        }
    }
}
