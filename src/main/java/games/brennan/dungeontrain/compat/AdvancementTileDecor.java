package games.brennan.dungeontrain.compat;

import com.mojang.blaze3d.systems.RenderSystem;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.CompletionistAdvancement;
import games.brennan.dungeontrain.advancement.StartAgainAdvancement;
import games.brennan.dungeontrain.advancement.TabCompleteAdvancements;
import games.brennan.dungeontrain.advancement.TabGateways;
import games.brennan.dungeontrain.client.CapstoneNeeds;
import games.brennan.dungeontrain.client.TrackedAdvancements;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.advancements.AdvancementWidgetType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;

import java.util.function.Consumer;

/**
 * How a Dungeon Train tile is decorated on the advancements screens, shared by the vanilla and
 * Better Advancements widget mixins so the two can't drift apart.
 *
 * <p>Two states, both only while the advancement is unearned: a tile the player is tracking gets
 * a yellow halo — the tile's own frame sprite, drawn slightly larger and tinted yellow behind it —
 * and a tile this life has ruled out is drawn at half opacity ({@link #beforeTile} sets the shader
 * colour, {@link #afterIcon} restores it). Both widgets draw the frame at
 * {@code (x + widget.x + 3, y + widget.y)}, 26×26, then the icon — and vanilla then recurses into
 * child widgets in the same call, so the colour must be restored right after the icon, not at the
 * end of {@code draw}, or the children inherit the fade. The hover tooltip ({@code drawHover})
 * redraws the frame over the top at full opacity — deliberately unfaded — and
 * {@link #wrapHoverFrame} puts the halo back behind it. A faded tile's incoming connector is
 * clipped at its frame ({@link #beginConnectorClip}) so the line doesn't show through it.</p>
 *
 * <p>While the mouse is over a capstone (the Everything Burrito or a tab-complete advancement), an
 * untracked tile it still needs gets the same halo in aqua ({@link CapstoneNeeds}).</p>
 *
 * <p>Both paths call {@link #enableBlend()} first: vanilla's sprite blit does not turn blending on
 * itself, and in the tree it happens to be off — a half-alpha shader colour was simply ignored
 * there, while the hover tooltip's translucent backdrop had already switched it on.</p>
 */
public final class AdvancementTileDecor {

    /** Opacity of a tile this life has ruled out. */
    private static final float DISQUALIFIED_ALPHA = 0.5f;
    /** Tint of the tracked halo — vanilla's "yellow" text colour. */
    private static final float HALO_R = 1.0f, HALO_G = 1.0f, HALO_B = 0.33f;
    /** Tint of the "still needed" halo shown while a capstone is hovered — vanilla's "aqua". */
    private static final float NEED_R = 0.33f, NEED_G = 1.0f, NEED_B = 1.0f;
    /**
     * The tab-complete frame: vanilla's challenge shape with a point on each side, in the colours the active
     * resource pack gives vanilla's challenge frame ({@link games.brennan.dungeontrain.client.StarFrameSpriteSource}),
     * so the "complete everything" advancements ({@link #hasStarFrame}) stand out by shape alone. The
     * advancement editor draws the same sprites.
     */
    private static final ResourceLocation TAB_COMPLETE_FRAME_UNOBTAINED =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "advancements/tab_complete_frame_unobtained");
    private static final ResourceLocation TAB_COMPLETE_FRAME_OBTAINED =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "advancements/tab_complete_frame_obtained");
    /** How far the halo frame extends past the tile on each side. */
    private static final int HALO_PAD = 2;
    /** Frame size both widgets blit. */
    private static final int TILE_SIZE = 26;
    /** Frame x offset from the widget origin, both widgets. */
    private static final int TILE_X_OFFSET = 3;

    private AdvancementTileDecor() {}

    /**
     * Call at the top of the widget's {@code draw}: draws the tracked halo behind the tile, then
     * fades a ruled-out tile. {@code originX/originY} are the tab origin passed to {@code draw};
     * {@code widgetX/widgetY} the widget's own position fields.
     */
    public static void beforeTile(GuiGraphics g, AdvancementNode node, AdvancementProgress progress,
                                  int originX, int originY, int widgetX, int widgetY) {
        ResourceLocation id = node.holder().id();
        boolean faded = AdvancementHintText.isGreyedOut(id, progress);
        float alpha = faded ? DISQUALIFIED_ALPHA : 1.0f;
        if (isTrackedAndUnearned(id, progress)) {
            drawHalo(g, node, originX + widgetX + TILE_X_OFFSET, originY + widgetY, alpha, HALO_R, HALO_G, HALO_B);
        } else if (CapstoneNeeds.highlights(node, progress)) {
            drawHalo(g, node, originX + widgetX + TILE_X_OFFSET, originY + widgetY, alpha, NEED_R, NEED_G, NEED_B);
        }
        if (faded) {
            enableBlend();
            g.setColor(1.0f, 1.0f, 1.0f, DISQUALIFIED_ALPHA);
        }
    }

    /**
     * The tile's own unobtained frame (task / goal / challenge shape), {@link #HALO_PAD} bigger on
     * every side and tinted yellow, so the highlight matches the box it sits behind. The plain
     * frame's neutral grey takes the tint cleanly. Drawn at the tile's own alpha: a faded tile over
     * a full-strength halo would read as a bright yellow tile, not a faded one.
     */
    private static void drawHalo(GuiGraphics g, AdvancementNode node, int left, int top, float alpha,
                                 float r, float gr, float b) {
        enableBlend();
        AdvancementType type = node.advancement().display().map(DisplayInfo::getType).orElse(AdvancementType.TASK);
        ResourceLocation frame = tileFrame(node, AdvancementWidgetType.UNOBTAINED.frameSprite(type));
        g.setColor(r, gr, b, alpha);
        g.blitSprite(frame, left - HALO_PAD, top - HALO_PAD, TILE_SIZE + 2 * HALO_PAD, TILE_SIZE + 2 * HALO_PAD);
        g.setColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    /** Call right after the widget renders its icon: restores the shader colour after a fade. */
    public static void afterIcon(GuiGraphics g, ResourceLocation id, AdvancementProgress progress) {
        if (AdvancementHintText.isGreyedOut(id, progress)) {
            g.setColor(1.0f, 1.0f, 1.0f, 1.0f);
        }
    }

    /**
     * Wraps a {@code blitSprite(sprite, x, y, w, h)} call inside {@code drawHover}. The hover
     * tooltip redraws the tile's frame on top of everything {@code draw} did, so the halo goes
     * behind it again here — at full strength: a hovered tile is being read, so it is not faded,
     * and the red line in the tooltip carries the "lost" message. The call is only touched when
     * the sprite is a tile frame ({@code advancements/<type>_frame_<state>}) — the tooltip's title
     * box goes through the same overload and is left alone.
     */
    public static void wrapHoverFrame(GuiGraphics g, ResourceLocation sprite, int x, int y,
                                      AdvancementNode node, AdvancementProgress progress,
                                      Consumer<ResourceLocation> blit) {
        if (node != null && sprite.getPath().contains("_frame_")
            && isTrackedAndUnearned(node.holder().id(), progress)) {
            drawHalo(g, node, x, y, 1.0f, HALO_R, HALO_G, HALO_B);
        }
        blit.accept(tileFrame(node, sprite));
    }

    /**
     * The frame sprite to draw for {@code node}: a tile frame ({@code <type>_frame_<state>}) of an
     * advancement with the star frame ({@link #hasStarFrame}) becomes the tab-complete frame in the same state;
     * anything else is returned unchanged. Used for the frame blit in {@code draw} (the only
     * {@code blitSprite} there, in vanilla and Better Advancements alike), the hover redraw and the halo.
     */
    public static ResourceLocation tileFrame(AdvancementNode node, ResourceLocation sprite) {
        String path = sprite.getPath();
        if (node == null || !path.contains("_frame_") || !hasStarFrame(TabGateways.layout(), node.holder().id())) {
            return sprite;
        }
        return path.endsWith("_unobtained") ? TAB_COMPLETE_FRAME_UNOBTAINED : TAB_COMPLETE_FRAME_OBTAINED;
    }

    /**
     * Does {@code id} wear the tab-complete frame? The tab-complete advancements and their in-tab copies,
     * the Everything Burrito and It's Not That Simple: the "complete everything" advancements. Pure over
     * the layout.
     */
    public static boolean hasStarFrame(TabGateways.Layout layout, ResourceLocation id) {
        return CompletionistAdvancement.ID.equals(id) || StartAgainAdvancement.ID.equals(id)
            || TabCompleteAdvancements.isTabCompleteOrCopy(layout, id);
    }

    /**
     * Call at the end of {@code draw}: a no-op in the normal case (the colour was already restored
     * after the icon), but guarantees no half-alpha colour ever outlives this widget's draw if a
     * widget skips its icon block.
     */
    public static void afterDraw(GuiGraphics g, ResourceLocation id, AdvancementProgress progress) {
        if (AdvancementHintText.isGreyedOut(id, progress)) {
            g.setColor(1.0f, 1.0f, 1.0f, 1.0f);
        }
    }

    /**
     * Better Advancements sets its own shader colour ({@code RenderUtil.setColor(rgb)}) immediately
     * before its frame blit and again before its icon, which would discard the fade set at HEAD.
     * Called right after each of those: keeps BA's RGB, restores the tile's alpha.
     */
    public static void reapplyFadeAfterColor(int rgb, AdvancementNode node, AdvancementProgress progress) {
        if (node == null || !AdvancementHintText.isGreyedOut(node.holder().id(), progress)) return;
        enableBlend();
        RenderSystem.setShaderColor(((rgb >> 16) & 0xFF) / 255.0f, ((rgb >> 8) & 0xFF) / 255.0f,
            (rgb & 0xFF) / 255.0f, DISQUALIFIED_ALPHA);
    }

    /** Half the tab's coordinate range on either side — a scissor bound that never clips anything real. */
    private static final int CLIP_FAR = 1 << 14;

    /**
     * Call at the top of the widget's {@code drawConnectivity}: when this tile is faded, clip the
     * connector drawn <em>to</em> it so it stops at the frame's left edge instead of running on
     * under the half-transparent tile. Both renderers bring the line in from the left (vanilla's
     * elbow, Better Advancements' elbow or direct line), so one clip — everything left of the frame
     * — covers them. Returns whether a scissor was pushed; the caller must then
     * {@link #endConnectorClip} exactly once, before recursing into children.
     */
    public static boolean beginConnectorClip(GuiGraphics g, AdvancementNode node, AdvancementProgress progress,
                                             int originX, int widgetX) {
        if (node == null || node.parent() == null) return false;
        if (!AdvancementHintText.isGreyedOut(node.holder().id(), progress)) return false;
        // Scissor rects are screen-space and the tab draws under a translated (BA: also scaled)
        // pose, so push the frame's left edge through the current matrix first.
        Vector3f edge = g.pose().last().pose().transformPosition(
            new Vector3f(originX + widgetX + TILE_X_OFFSET, 0.0f, 0.0f));
        g.enableScissor(-CLIP_FAR, -CLIP_FAR, Math.round(edge.x()), CLIP_FAR);
        return true;
    }

    public static void endConnectorClip(GuiGraphics g) {
        g.disableScissor();
    }

    /** Alpha-blend the following draws; left on, as every other translucent GUI draw does. */
    private static void enableBlend() {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    private static boolean isTrackedAndUnearned(ResourceLocation id, AdvancementProgress progress) {
        if (progress != null && progress.isDone()) return false;
        return TrackedAdvancements.isTracked(id);
    }
}
