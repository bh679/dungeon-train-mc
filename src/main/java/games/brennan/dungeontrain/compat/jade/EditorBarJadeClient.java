package games.brennan.dungeontrain.compat.jade;

import games.brennan.dungeontrain.client.EditorStatusHudOverlay;
import games.brennan.dungeontrain.client.live.LivePillSlot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import snownee.jade.api.Accessor;
import snownee.jade.api.callback.JadeAfterRenderCallback;
import snownee.jade.api.callback.JadeBeforeRenderCallback;
import snownee.jade.api.ui.IBoxElement;
import snownee.jade.api.ui.TooltipRect;

/**
 * While the editor status bar is on screen ({@link EditorStatusHudOverlay#barBounds}), moves Jade's
 * tooltip down under it instead of leaving it hidden behind the bar. Jade's rect is in GUI pixels.
 *
 * <p>Same add-then-undo shape as {@link LiveEyeJadeClient}, and registered after it: with the live
 * pill and the bar both shown, this sees the box already clear of the pill and adds only what the
 * bar still needs.</p>
 */
enum EditorBarJadeClient implements JadeBeforeRenderCallback, JadeAfterRenderCallback {
    INSTANCE;

    /** The shift still applied to {@link #shifted}, or 0. Render thread. */
    private int applied;
    private Rect2i shifted;

    @Override
    public boolean beforeRender(IBoxElement box, TooltipRect rect, GuiGraphics graphics, Accessor<?> accessor) {
        undo(); // a cancelled render last frame never reached afterRender
        Rect2i r = rect.rect;
        int shift = LivePillSlot.shift(r.getX(), r.getX() + r.getWidth(), r.getY(),
            EditorStatusHudOverlay.barBounds(graphics.guiWidth()));
        if (shift > 0) {
            r.setY(r.getY() + shift);
            applied = shift;
            shifted = r;
        }
        return false;
    }

    @Override
    public void afterRender(IBoxElement box, TooltipRect rect, GuiGraphics graphics, Accessor<?> accessor) {
        undo();
    }

    private void undo() {
        if (shifted != null) shifted.setY(shifted.getY() - applied);
        shifted = null;
        applied = 0;
    }
}
