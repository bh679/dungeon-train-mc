package games.brennan.dungeontrain.client.menu;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.CommonInputs;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * The red button of a confirmation that loses items: dim, with the seconds left after its label, until
 * its {@link ConfirmCountdown} runs out. It stays {@code active} throughout, because an inactive button
 * would swallow the presses the countdown counts. While the countdowns are on, hovering it says where to
 * turn them off.
 */
@OnlyIn(Dist.CLIENT)
final class ConfirmCountdownButton extends ColorTintedButton {

    private static final Component TURN_OFF_TIP = Component.translatable("gui.dungeontrain.confirm_countdown.tip");

    private final Component label;
    private final ConfirmCountdown countdown;
    /** Enter or Space is down: its key repeats are not presses. */
    private boolean keyHeld;

    ConfirmCountdownButton(int x, int y, int width, int height, Component label,
                           ConfirmCountdown countdown, Runnable onConfirm) {
        super(x, y, width, height, label, 1.0F, 0.30F, 0.30F, b -> onConfirm.run());
        this.label = label;
        this.countdown = countdown;
        if (ClientDisplayConfig.isConfirmCountdowns()) setTooltip(Tooltip.create(TURN_OFF_TIP));
        refreshLabel();
    }

    @Override
    public void onPress() {
        if (countdown.press(Util.getMillis())) super.onPress();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!CommonInputs.selected(keyCode)) return super.keyPressed(keyCode, scanCode, modifiers);
        if (keyHeld) return true;
        keyHeld = true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (CommonInputs.selected(keyCode)) keyHeld = false;
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    protected boolean isDimmed() {
        return !countdown.isReady(Util.getMillis());
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        refreshLabel();
        super.renderWidget(g, mouseX, mouseY, partialTick);
    }

    private void refreshLabel() {
        int seconds = countdown.secondsLeft(Util.getMillis());
        setMessage(seconds > 0 ? label.copy().append(" (" + seconds + "s)") : label);
    }
}
