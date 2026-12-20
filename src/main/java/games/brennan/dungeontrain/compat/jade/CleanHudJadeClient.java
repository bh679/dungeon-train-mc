package games.brennan.dungeontrain.compat.jade;

import games.brennan.dungeontrain.client.videotools.CleanHud;
import net.minecraft.client.gui.GuiGraphics;
import snownee.jade.api.Accessor;
import snownee.jade.api.callback.JadeBeforeRenderCallback;
import snownee.jade.api.ui.IBoxElement;
import snownee.jade.api.ui.TooltipRect;

/** Keeps Jade's tooltip off the screen while the {@link CleanHud} is on. */
enum CleanHudJadeClient implements JadeBeforeRenderCallback {
    INSTANCE;

    /** @return true to cancel the draw (Jade's contract). */
    @Override
    public boolean beforeRender(IBoxElement box, TooltipRect rect, GuiGraphics graphics, Accessor<?> accessor) {
        return CleanHud.isOn();
    }
}
