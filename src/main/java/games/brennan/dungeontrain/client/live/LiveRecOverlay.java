package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.live.audio.LiveMic;
import games.brennan.dungeontrain.config.LiveFeedClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

/**
 * The streamer's viewfinder: while the camcorder is broadcasting, four thin frame corners and one status
 * line top-left: a blinking red record dot, LIVE, an eye and how many are
 * watching (players at a TV or wearing one, plus website viewers, {@link LiveStreamController#viewerCount()};
 * it appears with the relay's first heartbeat reply), then the mic. The top-right stays clear for the
 * pinned live viewer ({@link LiveHeadViewer}). Only the wearer sees it. {@link LiveHudLayout} decides where
 * each part goes, for drawing and for clicks alike; {@link LiveHudStyle} is the look.
 *
 * <p>Drawn once the whole frame is finished ({@link RenderFrameEvent.Post}) at {@link EventPriority#LOW},
 * i.e. after {@link LiveStreamController} has grabbed the frame for the stream (NORMAL), so the
 * viewfinder never reaches the broadcast. On screen it still sits above the HUD, above any open
 * screen such as the inventory, and above other mods' corner widgets; {@link LiveHeadViewer}
 * (LOWEST) layers over it. F1 hides it with the rest of the HUD only while no screen is open.</p>
 *
 * <p>While the stream carries on after death ({@link LivePostMortem}) an End Stream button follows the
 * line. It is drawn in the same pass, so it never reaches the broadcast either; being outside any
 * screen's widget list, its click is caught in {@link #onMousePressed}.</p>
 *
 * <p>On a stream that carries a mic track ({@link LiveMic#enabled()}) the mic ends the line: crossed out
 * in red while it is off. In play it is a small icon only; with a screen open, where the mouse can reach
 * it, it is a button that flips the one mic switch, the Microphone option (Toggle Mic,
 * {@link LiveMicHotkeys}, and the Stream tab flip the same one). With push to talk set it shows dimmed
 * until the key is held. While the mic is heard it fills with green from the bottom as loud as the voice
 * is ({@link LiveMic#level()}), with five small bars beside it for how loud the
 * last moments were ({@link LiveMic#bars()}).</p>
 *
 * <p>While the mic is off, a second line says how to turn it on ({@link MicHint}): for the first
 * seconds of the stream, and again each time a container screen such as the inventory closes with
 * the mic still off, since that is where the button is.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class LiveRecOverlay {

    static final long BLINK_MS = 500;
    /** An open eye with its pupil, one cell per GUI pixel; 7 tall like a digit. */
    static final String[] EYE = {
        "....###....",
        "..##...##..",
        ".#..###..#.",
        "#..#####..#",
        ".#..###..#.",
        "..##...##..",
        "....###....",
    };
    private static final Component LABEL = Component.translatable("gui.dungeontrain.live.badge");
    private static final Component END_STREAM = Component.translatable("gui.dungeontrain.live.end_stream");
    /** The mic, one cell per GUI pixel. */
    static final String[] MIC = {
        "..###..",
        "..###..",
        "..###..",
        "#.###.#",
        "#.###.#",
        ".#...#.",
        "..###..",
        "...#...",
        ".#####.",
    };
    /** How tall a level bar can get, in GUI pixels. */
    private static final int BAR_MAX = 7;
    private static final int GLYPH_SHADOW = 0xFF3F3F3F;
    private static final int MIC_DIM = 0x80FFFFFF;
    private static final int MIC_OFF = 0x90FFFFFF;
    private static final int MIC_SLASH = 0xFFE62E2E;
    private static final int LEVEL = 0xFF54FF54;
    private static final int LEVEL_SHADOW = 0xFF173D17;
    private static final int DOT_SHINE = 0xFFFFA0A0;
    private static final int END_TEXT = 0xFFFF8080;
    /** The eye's runs, same layout. */
    static final int[][] EYE_SPANS = spans(EYE[0].length(), EYE.length, (col, row) -> EYE[row].charAt(col) == '#');
    static final int[][] MIC_SPANS = spans(MIC[0].length(), MIC.length, (col, row) -> MIC[row].charAt(col) == '#');
    /** Reused by {@link #guiPass} each frame instead of two fresh matrices. */
    private static final Matrix4f SAVED_PROJECTION = new Matrix4f();
    private static final Matrix4f GUI_PROJECTION = new Matrix4f();

    private LiveRecOverlay() {}

    /** On for the first half of every second — the blink every camcorder has. */
    static boolean dotOn(long nowMs) {
        return (nowMs / BLINK_MS) % 2 == 0;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onFrameEnd(RenderFrameEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !LiveStreamController.get().streaming()) return;
        if (mc.screen == null && mc.options.hideGui) return;
        guiPass(LiveRecOverlay::draw);
    }

    /**
     * Draw {@code painter} straight onto the main target after the frame is finished, with the same
     * orthographic setup vanilla uses for the HUD (so GUI pixels are GUI pixels), and restore the
     * matrices afterwards. Shared with {@link LiveHeadViewer}.
     */
    static void guiPass(Consumer<GuiGraphics> painter) {
        Minecraft mc = Minecraft.getInstance();
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        Matrix4f savedProjection = SAVED_PROJECTION.set(RenderSystem.getProjectionMatrix());
        VertexSorting savedSorting = RenderSystem.getVertexSorting();
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        try {
            RenderSystem.setProjectionMatrix(GUI_PROJECTION.setOrtho(0f, w, h, 0f, 1000f, ClientHooks.getGuiFarPlane()),
                VertexSorting.ORTHOGRAPHIC_Z);
            modelView.translation(0f, 0f, 10000f - ClientHooks.getGuiFarPlane());
            RenderSystem.applyModelViewMatrix();
            mc.getMainRenderTarget().bindWrite(true);
            // The frame's depth is still in the buffer: without clearing it, whatever was drawn high (a toast, the
            // effect list's text) cuts holes in what is drawn here.
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
            GuiGraphics g = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
            painter.accept(g);
            g.flush();
        } finally {
            modelView.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(savedProjection, savedSorting);
        }
    }

    /** The line as it stands now, for drawing and for clicks. */
    private record View(LiveHudLayout layout, String viewers, List<FormattedCharSequence> hint) {}

    /**
     * Everything a {@link View} is worked out from. {@code hintKey} is the mic key the hint names, or null while
     * there is no hint; the last three decide how wide text is.
     */
    private record Inputs(int viewers, boolean mic, boolean bars, boolean screen, boolean postMortem,
                          @Nullable LivePillSlot.Bounds tag, int boxLeft, int topInset, @Nullable Component hintKey,
                          Language language, boolean unicodeFont, boolean japaneseGlyphs) {}

    @Nullable private static Inputs lastInputs;
    @Nullable private static View lastView;

    /** The line for this moment, worked out again only when one of its {@link Inputs} changed. Render thread only. */
    private static View view(Minecraft mc) {
        Inputs in = inputs(mc);
        // During a resource reload the language and the fonts change at different moments: remember nothing.
        if (mc.getOverlay() != null) {
            lastInputs = null;
            lastView = null;
            return view(mc.font, in);
        }
        if (lastView == null || !in.equals(lastInputs)) {
            lastView = view(mc.font, in);
            lastInputs = in;
        }
        return lastView;
    }

    private static Inputs inputs(Minecraft mc) {
        LiveStreamController live = LiveStreamController.get();
        boolean screen = mc.screen != null;
        return new Inputs(live.viewerCount(), LiveMic.enabled(), LiveMic.on() && LiveMic.transmitting(), screen,
            live.postMortem(), screen ? null : LivePillSlot.bounds(mc.getWindow().getGuiScaledWidth()),
            LiveHeadViewer.streamerBoxLeft(mc), LiveHudStyle.topInset(mc),
            !screen && micHintShowing() ? LiveMicHotkeys.toggleKeyName() : null,
            Language.getInstance(), mc.options.forceUnicodeFont().get(), mc.options.japaneseGlyphVariants().get());
    }

    private static View view(Font font, Inputs in) {
        int count = in.viewers();
        String full = count < 0 ? "" : LiveHudLayout.viewers(count);
        String brief = count < 0 ? "" : LiveHudLayout.shortViewers(count);
        var parts = new LiveHudLayout.Parts(font.width(LABEL),
            count < 0 ? -1 : font.width(full), count < 0 ? -1 : font.width(brief), in.mic(), in.bars(),
            in.screen(), in.postMortem() ? font.width(END_STREAM) : 0, in.tag(), in.boxLeft());
        List<FormattedCharSequence> hint = in.hintKey() != null
            ? font.split(Component.translatable("gui.dungeontrain.live.mic_hint", in.hintKey()),
                LiveHudLayout.hintWidth(parts))
            : List.of();
        int hintW = 0;
        for (FormattedCharSequence line : hint) hintW = Math.max(hintW, font.width(line));
        LiveHudLayout layout = LiveHudLayout.of(parts, hintW, hint.size(), in.topInset());
        return new View(layout, layout.fullNumber() ? full : brief, hint);
    }

    private static void draw(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        View v = view(mc);
        LiveHudLayout at = v.layout();
        int y = at.textY();
        long now = System.currentTimeMillis();
        LiveHudStyle.corners(g, g.guiWidth(), g.guiHeight(), LiveHudStyle.topInset(mc));
        LiveHudStyle.card(g, at.strip());
        if (dotOn(now)) recordDot(g, LiveHudLayout.LEFT, y);
        if (at.labelX() >= 0) g.drawString(font, LABEL, at.labelX(), y, LiveHudStyle.WHITE, true);
        if (at.viewersX() >= 0) {
            if (at.labelX() >= 0) LiveHudStyle.divider(g, at.viewersX() - LiveHudLayout.DIVIDER_GAP, y);
            if (at.eye()) {
                LiveHudStyle.mask(g, EYE_SPANS, at.viewersX() + 1, y + 1, GLYPH_SHADOW);
                LiveHudStyle.mask(g, EYE_SPANS, at.viewersX(), y, LiveHudStyle.WHITE);
            }
            g.drawString(font, v.viewers(), at.viewersX() + (at.eye() ? LiveHudLayout.EYE_W : 0), y, LiveHudStyle.WHITE, true);
        }
        if (at.micX() >= 0) {
            if (at.labelX() >= 0 || at.viewersX() >= 0) LiveHudStyle.divider(g, at.micX() - LiveHudLayout.DIVIDER_GAP, y);
            mic(g, at.micX(), y - 1);
            if (at.barsX() >= 0) levelBars(g, at.barsX(), y);
        }
        for (int i = 0; i < v.hint().size(); i++) {
            g.drawString(font, v.hint().get(i), LiveHudLayout.LEFT, at.hintY() + i * LiveHudLayout.HINT_LINE_H,
                LiveHudStyle.GREY, true);
        }
        double[] mouse = LiveHudStyle.mouse(mc);
        if (at.endStream() != null) endStreamButton(g, font, at.endStream(), mouse);
        if (at.micButton() != null) micButton(g, font, at.micButton(), mouse); // last: its tooltip goes over the rest
    }

    /** A 7-pixel round record light with a glint. */
    private static void recordDot(GuiGraphics g, int x, int y) {
        LiveHudStyle.notched(g, x, y, 7, 7, 1, LiveHudStyle.RED);
        g.fill(x + 2, y + 1, x + 4, y + 2, DOT_SHINE);
    }

    /** The hint is for a stream with a mic track whose mic is off and not barred, while its window is open. */
    private static boolean micHintShowing() {
        if (!LiveMic.enabled() || LiveMic.on() || LiveMic.barred()) return false;
        return MicHint.showing(System.currentTimeMillis(), LiveStreamController.get().streamStartedMs());
    }

    /**
     * When the "how to turn the mic on" line shows: the first {@link #FIRST_MS} of a stream, and
     * {@link #AFTER_CLOSE_MS} after each container screen closes with the mic still off.
     */
    static final class MicHint {
        static final long FIRST_MS = 8000;
        static final long AFTER_CLOSE_MS = 8000;
        private static volatile long until;

        private MicHint() {}

        /** A container screen (the inventory) closed with the mic off: show the line again for a while. */
        static void screenClosed(long nowMs) {
            until = nowMs + AFTER_CLOSE_MS;
        }

        static boolean showing(long nowMs, long streamStartedMs) {
            return nowMs - streamStartedMs < FIRST_MS || nowMs < until;
        }

        static void reset() {
            until = 0;
        }
    }

    /** A container screen closing with the mic still off: the hint comes back for a while. */
    @SubscribeEvent
    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?>)) return;
        if (!LiveStreamController.get().streaming() || !LiveMic.enabled() || LiveMic.on()) return;
        MicHint.screenClosed(System.currentTimeMillis());
    }

    /**
     * The mic as it is now: white, filled with green from the bottom as loud as the voice is
     * ({@link LiveMic#level()}); dimmed on push to talk with the key up; faded and crossed out when off.
     */
    private static void mic(GuiGraphics g, int x, int y) {
        boolean on = LiveMic.on();
        boolean heard = on && LiveMic.transmitting();
        if (heard) LiveHudStyle.mask(g, MIC_SPANS, x + 1, y + 1, GLYPH_SHADOW);
        int filledFrom = heard ? MIC.length - Math.round(LiveMic.level() * MIC.length) : MIC.length;
        int base = heard ? LiveHudStyle.WHITE : on ? MIC_DIM : MIC_OFF;
        for (int[] run : MIC_SPANS) {
            g.fill(x + run[0], y + run[2], x + run[1], y + run[2] + 1, run[2] >= filledFrom ? LEVEL : base);
        }
        if (on) return;
        for (int i = 0; i < MIC.length; i++) g.fill(x - 1 + i, y + i, x + i, y + i + 1, MIC_SLASH);
    }

    /** Five bars, newest on the right, each as tall as that moment was loud; a flat row of dots while it is quiet. */
    private static void levelBars(GuiGraphics g, int x, int y) {
        float[] bars = LiveMic.bars();
        for (int i = 0; i < bars.length; i++) {
            int h = barHeight(bars[i]);
            int bx = x + i * 2;
            g.fill(bx + 1, y + 8 - h, bx + 2, y + 8, LEVEL_SHADOW);
            g.fill(bx, y + 7 - h, bx + 1, y + 7, LEVEL);
        }
    }

    /** A bar's height at {@code level} (0 to 1): 1 in silence, {@link #BAR_MAX} at the loudest. */
    static int barHeight(float level) {
        return 1 + Math.round(Math.max(0f, Math.min(1f, level)) * (BAR_MAX - 1));
    }

    private static void micButton(GuiGraphics g, Font font, LiveHeadViewer.Box b, double[] mouse) {
        boolean hover = LiveStreamSettingsButton.contains(b, mouse[0], mouse[1]);
        LiveHudStyle.button(g, b, hover, false);
        mic(g, b.x() + (b.w() - MIC[0].length()) / 2, b.y() + (b.h() - MIC.length) / 2);
        if (hover) g.renderTooltip(font, micTooltip(LiveMic.on()), (int) mouse[0], (int) mouse[1]);
    }

    private static Component micTooltip(boolean on) {
        // Barred by the relay mid-stream: the icon shows off, and the tip says it is off for this streamer.
        if (LiveMic.barred()) return Component.translatable("chat.dungeontrain.live.mic_barred");
        if (!on) return Component.translatable("gui.dungeontrain.live.mic_tip_off");
        return Component.translatable(LiveFeedClientConfig.micPushToTalk()
            ? "gui.dungeontrain.live.mic_tip_on_ptt" : "gui.dungeontrain.live.mic_tip_on");
    }

    private static void endStreamButton(GuiGraphics g, Font font, LiveHeadViewer.Box b, double[] mouse) {
        LiveHudStyle.button(g, b, LiveStreamSettingsButton.contains(b, mouse[0], mouse[1]), true);
        g.drawString(font, END_STREAM, b.x() + LiveHudLayout.END_PAD_X, b.y() + LiveHudLayout.STRIP_PAD, END_TEXT, true);
    }

    /** A click on the End Stream button ends the post-mortem stream and goes no further. */
    @SubscribeEvent
    public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return;
        LiveStreamController live = LiveStreamController.get();
        if (!live.streaming()) return;
        Minecraft mc = Minecraft.getInstance();
        LiveHudLayout at = view(mc).layout();
        if (at.micButton() != null
            && LiveStreamSettingsButton.contains(at.micButton(), event.getMouseX(), event.getMouseY())) {
            event.setCanceled(true);
            LiveMicHotkeys.toggle(LiveMic.Source.INVENTORY);
            return;
        }
        if (at.endStream() == null
            || !LiveStreamSettingsButton.contains(at.endStream(), event.getMouseX(), event.getMouseY())) return;
        event.setCanceled(true);
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f));
        live.endPostMortem();
    }

    /** A {@code w}×{@code h} mask as horizontal runs {x0 (inclusive), x1 (exclusive), y}. */
    static int[][] spans(int w, int h, BiPredicate<Integer, Integer> set) {
        List<int[]> runs = new ArrayList<>();
        for (int y = 0; y < h; y++) {
            int x = 0;
            while (x < w) {
                if (!set.test(x, y)) { x++; continue; }
                int start = x;
                while (x < w && set.test(x, y)) x++;
                runs.add(new int[] {start, x, y});
            }
        }
        return runs.toArray(new int[0][]);
    }
}
