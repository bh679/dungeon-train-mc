package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.menu.PauseMenuActionButton;
import games.brennan.dungeontrain.client.menu.RelayReachPoller;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/**
 * A title-screen New World button. Its word and colour say two things at once: whether the run it starts
 * wakes a waiting nap ({@link NextRunNap}), and whether the game can reach the Dungeon Train server
 * ({@link RelayReachPoller}); hovering says why when it cannot. {@link NewWorldLook} holds the table. Told
 * again through {@link #setReboard} whenever the nap answer may have changed while the title screen stayed
 * up; the connection answer is read every frame.
 */
final class NewWorldButton extends PauseMenuActionButton {

    private boolean reboard;
    private NewWorldLook shown;

    NewWorldButton(boolean reboard, int x, int y, int w, int h, OnPress onPress) {
        super(x, y, w, h, Component.translatable(NewWorldLook.NEW_WORLD_KEY), 1.0F, 1.0F, 1.0F, false, onPress);
        setReboard(reboard);
    }

    /** Whether the run it starts wakes a waiting nap. */
    void setReboard(boolean waits) {
        reboard = waits;
        refresh();
    }

    /** Take the current look; the label and tooltip are only rebuilt when it changed. */
    private void refresh() {
        NewWorldLook next = NewWorldLook.of(reboard, RelayReachPoller.state(), RelayReachPoller.reason());
        if (next.equals(shown)) return;
        shown = next;
        setMessage(Component.translatable(next.labelKey()));
        setTooltip(next.tooltipKey() == null ? null : Tooltip.create(Component.translatable(next.tooltipKey())));
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        refresh();
        super.renderWidget(g, mouseX, mouseY, partialTick);
    }

    @Override
    protected float tintR() {
        return shown.r();
    }

    @Override
    protected float tintG() {
        return shown.g();
    }

    @Override
    protected float tintB() {
        return shown.b();
    }
}
