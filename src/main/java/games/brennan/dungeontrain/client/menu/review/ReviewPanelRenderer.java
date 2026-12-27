package games.brennan.dungeontrain.client.menu.review;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.menu.MenuRenderStates;
import games.brennan.dungeontrain.client.menu.MenuRowPainter;
import games.brennan.dungeontrain.client.menu.WorldSprites;
import games.brennan.dungeontrain.client.menu.editorscreen.EditorScreenLang;
import games.brennan.dungeontrain.client.review.ReviewClientState;
import games.brennan.dungeontrain.client.review.ReviewControls;
import games.brennan.dungeontrain.client.review.ReviewSprites;
import games.brennan.dungeontrain.client.review.ReviewStatusLines;
import games.brennan.dungeontrain.compat.vista.VistaRenderPass;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.editor.review.ReviewPhase;
import games.brennan.dungeontrain.net.ReviewStatePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.Comparator;
import java.util.List;

/** Draws the review panels ({@link ReviewPanelLayout}) in the style of the other editor panels. */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ReviewPanelRenderer {

    private static final RenderType QUAD = MenuRenderStates.translucentQuad(DungeonTrain.MOD_ID + ":review_quad");
    private static final RenderType QUAD_COVERED = MenuRenderStates.seeThroughQuad(DungeonTrain.MOD_ID + ":review_quad_covered");

    /** Further off than this the words cannot be read, so the panel is not drawn. */
    private static final double RANGE = 24.0;
    /** How far text and pictures sit in front of the panel. */
    private static final double LIFT = 0.004;
    private static final double INSET = 0.005;
    private static final double ICON_SIZE = 0.18;

    private static final int BACKDROP = 0xC8000000;
    private static final int TITLE = 0xFFFFEEBB;
    private static final int OWNER = 0xFFCCCCCC;
    private static final int STATUS = 0xFFFFEEBB;
    private static final int DISABLED = 0x18FFFFFF;
    private static final int DISABLED_INK = 0x60FFFFFF;
    private static final int WHITE = 0xFFFFFFFF;

    /** Everything one panel's drawing needs besides its layout. */
    private record Brush(PoseStack ps, MultiBufferSource buffer, Font font, boolean covered) {}

    private ReviewPanelRenderer() {}

    /** This frame's layout, also used by the raycast. {@code atBuild} is the See Build panel's. */
    static ReviewPanelLayout.Layout layout(boolean atBuild) {
        ReviewStatePacket state = ReviewClientState.snapshot();
        boolean seeing = atBuild || state.phase() == ReviewPhase.SEEING_BUILD;
        return ReviewPanelLayout.build(state, seeing,
            ReviewStatusLines.wrapped(state, Minecraft.getInstance().font, ReviewPanelLayout.statusWidth()));
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (!ReviewClientState.active() || ReviewPanels.placements().isEmpty()) return;
        // Not inside a TV or mirror pass: the camera there is not the player's, so hover would be lost.
        if (!VistaRenderPass.isNestedRender()) ReviewPanelRaycast.updateHovered();

        Minecraft mc = Minecraft.getInstance();
        Vec3 eye = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        // Furthest first and each on its own, or a panel behind another is written over it.
        List<ReviewPanelPlacement> furthestFirst = ReviewPanels.placements().stream()
            .filter(panel -> panel.readableFrom(eye, RANGE))
            .sorted(Comparator.comparingDouble((ReviewPanelPlacement panel) -> panel.centre().distanceToSqr(eye)).reversed())
            .toList();
        for (ReviewPanelPlacement panel : furthestFirst) {
            if (panel.covered()) {
                drawThroughBlocks(buffer, () -> drawPanel(event.getPoseStack(), buffer, mc.font, panel, eye));
            } else {
                drawPanel(event.getPoseStack(), buffer, mc.font, panel, eye);
                buffer.endBatch();
            }
        }
    }

    /**
     * Run {@code draw} with the depth test off. The see-through render types only leave the test as they find
     * it, and after the translucent blocks it is on, so without this the panel is hidden like any other.
     */
    private static void drawThroughBlocks(MultiBufferSource.BufferSource buffer, Runnable draw) {
        buffer.endBatch();
        RenderSystem.disableDepthTest();
        draw.run();
        buffer.endBatch();
        RenderSystem.enableDepthTest();
    }

    private static void drawPanel(PoseStack ps, MultiBufferSource buffer, Font font, ReviewPanelPlacement panel, Vec3 eye) {
        Vec3 at = panel.centre().subtract(eye);
        Vec3 right = panel.right();
        Vec3 up = panel.up();
        Vec3 normal = panel.normal();
        float scale = (float) ClientDisplayConfig.getWorldspaceScale();
        ps.pushPose();
        ps.translate(at.x, at.y, at.z);
        ps.mulPose(new Quaternionf().setFromNormalized(new Matrix3f(
            (float) right.x, (float) right.y, (float) right.z,
            (float) up.x, (float) up.y, (float) up.z,
            (float) normal.x, (float) normal.y, (float) normal.z)));
        ps.scale(scale, scale, scale);
        ReviewPanels.Hover hover = ReviewPanels.hovered();
        draw(new Brush(ps, buffer, font, panel.covered()), layout(panel.isSeeBuild()),
            hover.spot() == panel.anchor().spot() ? hover.hit() : ReviewPanelLayout.Hit.NONE);
        ps.popPose();
    }

    private static void draw(Brush brush, ReviewPanelLayout.Layout layout, ReviewPanelLayout.Hit hit) {
        quad(brush, layout.x1(), layout.y1(), layout.x2(), layout.y2(), BACKDROP);
        drawTitle(brush, layout);
        for (ReviewPanelLayout.Button button : layout.buttons()) {
            drawButton(brush, button, hit.action().filter(button.action()::equals).isPresent());
        }
        double y = layout.statusY();
        for (String line : layout.status()) {
            text(brush, line, 0, y, ReviewPanelLayout.SMALL_SCALE, STATUS);
            y -= ReviewPanelLayout.STATUS_H;
        }
    }

    private static void drawTitle(Brush brush, ReviewPanelLayout.Layout layout) {
        double width = (ReviewPanelLayout.HALF_W - ReviewPanelLayout.PAD) * 2;
        ReviewControls.current(ReviewClientState.snapshot()).ifPresentOrElse(row -> {
            text(brush, fit(brush, ReviewControls.nameOf(row), width, ReviewPanelLayout.TEXT_SCALE),
                0, layout.titleY(), ReviewPanelLayout.TEXT_SCALE, TITLE);
            if (row.ownerName().isEmpty()) return;
            text(brush, fit(brush, EditorScreenLang.text(EditorScreenLang.REVIEW_BY, row.ownerName()), width,
                ReviewPanelLayout.SMALL_SCALE), 0, layout.ownerY(), ReviewPanelLayout.SMALL_SCALE, OWNER);
        }, () -> text(brush, fit(brush, EditorScreenLang.text(EditorScreenLang.REVIEW_TITLE), width,
            ReviewPanelLayout.TEXT_SCALE), 0, layout.titleY(), ReviewPanelLayout.TEXT_SCALE, TITLE));
    }

    private static void drawButton(Brush brush, ReviewPanelLayout.Button b, boolean hot) {
        int fill = !b.enabled() ? DISABLED : hot ? MenuRowPainter.CELL_HOVER
            : b.selected() ? MenuRowPainter.HIGHLIGHT : MenuRowPainter.CELL_IDLE;
        quad(brush, b.x1() + INSET, b.y1() + INSET, b.x2() - INSET, b.y2() - INSET, fill);
        double cx = (b.x1() + b.x2()) / 2;
        double cy = (b.y1() + b.y2()) / 2;
        if (b.action().isVote()) {
            WorldSprites.draw(brush.ps(), brush.buffer(), ReviewSprites.of(b.action().vote(), b.selected(), hot && b.enabled()),
                cx, cy, ICON_SIZE, LIFT, b.enabled() ? WHITE : DISABLED_INK, brush.covered());
            return;
        }
        String label = fit(brush, EditorScreenLang.text(b.action().labelKey()),
            b.x2() - b.x1() - INSET * 4, ReviewPanelLayout.TEXT_SCALE);
        text(brush, label, cx, cy, ReviewPanelLayout.TEXT_SCALE,
            !b.enabled() ? DISABLED_INK : hot ? MenuRowPainter.TEXT_ON_HOVER : WHITE);
    }

    /** {@code text} cut to {@code width} blocks. */
    private static String fit(Brush brush, String text, double width, double scale) {
        int avail = (int) (width / scale);
        return brush.font().width(text) <= avail ? text : MenuRowPainter.ellipsize(brush.font(), text, avail);
    }

    private static void text(Brush brush, String text, double cx, double cy, double textScale, int colour) {
        PoseStack ps = brush.ps();
        float scale = (float) textScale;
        ps.pushPose();
        ps.translate(cx, cy, LIFT);
        ps.scale(scale, -scale, scale);
        brush.font().drawInBatch(text, -brush.font().width(text) / 2f, -brush.font().lineHeight / 2f, colour, false,
            ps.last().pose(), brush.buffer(), brush.covered() ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL,
            0, LightTexture.FULL_BRIGHT);
        ps.popPose();
    }

    private static void quad(Brush brush, double x1, double y1, double x2, double y2, int argb) {
        VertexConsumer vc = brush.buffer().getBuffer(brush.covered() ? QUAD_COVERED : QUAD);
        Matrix4f mat = brush.ps().last().pose();
        vc.addVertex(mat, (float) x1, (float) y1, 0).setColor(argb);
        vc.addVertex(mat, (float) x2, (float) y1, 0).setColor(argb);
        vc.addVertex(mat, (float) x2, (float) y2, 0).setColor(argb);
        vc.addVertex(mat, (float) x1, (float) y2, 0).setColor(argb);
    }
}
