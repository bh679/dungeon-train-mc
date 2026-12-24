package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.menu.PauseMenuActionButton;
import net.minecraft.network.chat.Component;

/**
 * A title-screen New World button: blue and reading "Reboard" when the run it starts wakes a waiting nap
 * ({@link NextRunNap}), otherwise the plain "New World". Told again through {@link #setReboard} whenever something
 * the answer depends on may have changed while the title screen stayed up.
 */
final class NewWorldButton extends PauseMenuActionButton {

    private static final Component NEW_WORLD_LABEL = Component.translatable("gui.dungeontrain.new_world");
    private static final Component REBOARD_LABEL = Component.translatable("gui.dungeontrain.new_world.reboard");
    /** Sprite tint while it reads Reboard (blue; blue channel stays 1). */
    private static final float REBOARD_TINT_R = 0.35F;
    private static final float REBOARD_TINT_G = 0.6F;

    private boolean reboard;

    NewWorldButton(boolean reboard, int x, int y, int w, int h, OnPress onPress) {
        super(x, y, w, h, NEW_WORLD_LABEL, 1.0F, 1.0F, 1.0F, false, onPress);
        setReboard(reboard);
    }

    /** Whether the run it starts wakes a waiting nap. */
    void setReboard(boolean waits) {
        reboard = waits;
        updateLabel();
    }

    private void updateLabel() {
        setMessage(reboard ? REBOARD_LABEL : NEW_WORLD_LABEL);
    }

    @Override
    protected float tintR() {
        return reboard ? REBOARD_TINT_R : super.tintR();
    }

    @Override
    protected float tintG() {
        return reboard ? REBOARD_TINT_G : super.tintG();
    }
}
