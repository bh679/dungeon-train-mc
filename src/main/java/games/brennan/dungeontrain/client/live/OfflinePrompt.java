package games.brennan.dungeontrain.client.live;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/**
 * What lies over the footage a feed loops while nobody is live: a big Live Eye with "Take over with a
 * Live Eye" under it, the two centred together and fading between half and fully solid.
 *
 * <p>Drawn as its own layer rather than into the video, because a TV squeezes the 16:9 picture onto a
 * square screen. The layout is in canvas units: the screen's shorter side is always {@link #CANVAS}
 * units, and one unit is one font pixel, so the prompt keeps its shape on a joined TV of any size.</p>
 *
 * <p>A placed TV is drawn by Vista's renderer, which knows nothing of replays. {@link LiveFeedSource}
 * calls {@link #note} as a renderer asks it for the frame, and {@code mixin/vista/TvBlockEntityRendererMixin}
 * (or {@link HeldTvScreen}) calls {@link #take} once the screen is drawn. Render thread only.</p>
 */
public final class OfflinePrompt {

    static final String TEXT_KEY = "gui.dungeontrain.live.offline_prompt";
    private static final ResourceLocation ICON =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "textures/item/live_headpiece_icon.png");

    /** The screen's shorter side, in canvas units. */
    static final float CANVAS = 90f;
    private static final int ICON_SIZE = 48;
    private static final int ICON_PIXELS = 16;
    private static final float ICON_TOP = 9f;
    private static final float TEXT_TOP = 63.5f;
    private static final float LINE_STEP = 10f;
    private static final float TEXT_MARGIN = 4f;

    static final long PULSE_MS = 2_000;
    static final float MIN_ALPHA = 0.5f;
    private static final int WHITE = 0xFFFFFF;

    /** In front of the screen by this much, plus {@link #LIFT_PER_BLOCK} for every block to the camera. */
    private static final float LIFT = 0.004f;
    /** Vista pulls its screen toward the camera in proportion to distance; this outruns it at any range. */
    private static final float LIFT_PER_BLOCK = 0.0005f;

    private static boolean noted;

    private OfflinePrompt() {}

    /** Whether {@code frame} is the footage of a finished stream, on screen now. Pure. */
    static boolean showsOver(LiveFeedSource.Frame frame) {
        return frame.kind() == LiveFeedSource.Kind.PICTURE && frame.replay();
    }

    /** How solid the prompt is at {@code nowMs}: {@link #MIN_ALPHA} to 1 and back every {@link #PULSE_MS}. Pure. */
    static float alphaAt(long nowMs) {
        double phase = 2 * Math.PI * Math.floorMod(nowMs, PULSE_MS) / PULSE_MS;
        float middle = (1f + MIN_ALPHA) / 2f;
        return middle + (1f - middle) * (float) Math.sin(phase);
    }

    /**
     * The scale that fits the widest line on a screen {@code width×height} (any unit); at most 1. Pure.
     */
    static float textScale(int widestLine, float width, float height) {
        float room = CANVAS * width / Math.min(width, height) - 2 * TEXT_MARGIN;
        return Math.min(1f, room / Math.max(1, widestLine));
    }

    /** The TV being drawn does ({@code true}) or does not show offline footage. */
    static void note(boolean offline) {
        noted = offline;
    }

    /** What {@link #note} was last told, once: a TV that never asked the live feed must not inherit it. */
    public static boolean take() {
        boolean was = noted;
        noted = false;
        return was;
    }

    /**
     * Over a screen in the world. {@code poseStack}'s origin is the screen's centre with the viewer
     * toward −Z, as Vista has it when it draws the picture; the screen is {@code width×height} blocks.
     */
    public static void drawInWorld(PoseStack poseStack, MultiBufferSource buffer, float width, float height) {
        float alpha = alphaAt(System.currentTimeMillis());
        float unit = Math.min(width, height) / CANVAS;
        Matrix4f screen = poseStack.last().pose();
        float distance = (float) Math.sqrt(screen.m30() * screen.m30() + screen.m31() * screen.m31() + screen.m32() * screen.m32());

        poseStack.pushPose();
        poseStack.translate(0, 0, -(LIFT + LIFT_PER_BLOCK * distance));
        // The viewer's right is −X and down is −Y; the font lifts letters off their shadow toward +Z.
        poseStack.scale(-unit, -unit, -unit);
        poseStack.translate(0, -CANVAS / 2f, 0);
        icon(buffer.getBuffer(RenderType.text(ICON)), poseStack.last().pose(), alpha);

        Font font = Minecraft.getInstance().font;
        String[] lines = lines();
        poseStack.translate(0, TEXT_TOP, 0);
        float scale = textScale(widest(font, lines), width, height);
        poseStack.scale(scale, scale, scale);
        for (int i = 0; i < lines.length; i++) {
            font.drawInBatch(lines[i], left(font, lines[i]), i * LINE_STEP, colour(alpha), true, poseStack.last().pose(),
                buffer, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
        }
        poseStack.popPose();
    }

    /** Over a picture on the HUD, in the box at {@code x, y}. */
    static void drawOnHud(GuiGraphics g, int x, int y, int width, int height) {
        float alpha = alphaAt(System.currentTimeMillis());
        float unit = Math.min(width, height) / CANVAS;
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(x + width / 2f, y + height / 2f, 0);
        pose.scale(unit, unit, 1f);
        pose.translate(0, -CANVAS / 2f, 0);

        pose.pushPose();
        pose.translate(-ICON_SIZE / 2f, ICON_TOP, 0);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.setColor(1f, 1f, 1f, alpha);
        g.blit(ICON, 0, 0, ICON_SIZE, ICON_SIZE, 0f, 0f, ICON_PIXELS, ICON_PIXELS, ICON_PIXELS, ICON_PIXELS);
        g.setColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();
        pose.popPose();

        Font font = Minecraft.getInstance().font;
        String[] lines = lines();
        pose.translate(0, TEXT_TOP, 0);
        float scale = textScale(widest(font, lines), width, height);
        pose.scale(scale, scale, 1f);
        for (int i = 0; i < lines.length; i++) {
            pose.pushPose();
            pose.translate(left(font, lines[i]), i * LINE_STEP, 0);
            g.drawString(font, lines[i], 0, 0, colour(alpha), true);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void icon(VertexConsumer vc, Matrix4f pose, float alpha) {
        float half = ICON_SIZE / 2f;
        float bottom = ICON_TOP + ICON_SIZE;
        corner(vc, pose, -half, ICON_TOP, 0f, 0f, alpha);
        corner(vc, pose, -half, bottom, 0f, 1f, alpha);
        corner(vc, pose, half, bottom, 1f, 1f, alpha);
        corner(vc, pose, half, ICON_TOP, 1f, 0f, alpha);
    }

    private static void corner(VertexConsumer vc, Matrix4f pose, float x, float y, float u, float v, float alpha) {
        vc.addVertex(pose, x, y, 0f).setColor(1f, 1f, 1f, alpha).setUv(u, v).setLight(LightTexture.FULL_BRIGHT);
    }

    private static String[] lines() {
        return Component.translatable(TEXT_KEY).getString().split("\n");
    }

    private static int widest(Font font, String[] lines) {
        int widest = 0;
        for (String line : lines) widest = Math.max(widest, font.width(line));
        return widest;
    }

    private static float left(Font font, String line) {
        return -(font.width(line) - 1) / 2f;
    }

    private static int colour(float alpha) {
        return Math.round(alpha * 255f) << 24 | WHITE;
    }
}
