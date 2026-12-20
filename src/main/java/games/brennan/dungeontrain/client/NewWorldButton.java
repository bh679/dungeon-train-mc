package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.menu.PauseMenuActionButton;
import net.minecraft.network.chat.Component;

/**
 * A title-screen New World button: blue and reading "Reboard" when the run it starts wakes a waiting nap
 * ({@link NextRunNap}), otherwise the plain "New World". Asked again by {@link #refresh} whenever something
 * the answer depends on may have changed while the title screen stayed up.
 *
 * <p>While it would start a live run with perks before their launch ({@link #offerEarlyPerks}) it is dark red
 * and its label starts with a star.</p>
 */
final class NewWorldButton extends PauseMenuActionButton {

    private static final Component NEW_WORLD_LABEL = Component.translatable("gui.dungeontrain.new_world");
    private static final Component REBOARD_LABEL = Component.translatable("gui.dungeontrain.new_world.reboard");
    /** Sprite tint while it reads Reboard (blue; blue channel stays 1). */
    private static final float REBOARD_TINT_R = 0.35F;
    private static final float REBOARD_TINT_G = 0.6F;

    private static final String EARLY_PERKS_MARK = "\u2726 ";
    private static final float EARLY_PERKS_TINT_R = 0.55F;
    private static final float EARLY_PERKS_TINT_GB = 0.08F;

    /** Starts a creative world, which is Free Play whatever else is set. */
    private final boolean creative;
    private boolean reboard;
    private boolean earlyPerks;

    NewWorldButton(boolean creative, int x, int y, int w, int h, OnPress onPress) {
        super(x, y, w, h, NEW_WORLD_LABEL, 1.0F, 1.0F, 1.0F, false, onPress);
        this.creative = creative;
        refresh();
    }

    void refresh() {
        reboard = NextRunNap.waitingSlot(creative).isPresent();
        updateLabel();
    }

    /** Whether pressing it now starts perks early. Called every frame. */
    void offerEarlyPerks(boolean offer) {
        if (offer == earlyPerks) return;
        earlyPerks = offer;
        updateLabel();
    }

    boolean offersEarlyPerks() {
        return earlyPerks;
    }

    private void updateLabel() {
        Component label = reboard ? REBOARD_LABEL : NEW_WORLD_LABEL;
        setMessage(earlyPerks ? Component.literal(EARLY_PERKS_MARK).append(label) : label);
    }

    @Override
    protected float tintR() {
        if (earlyPerks) return EARLY_PERKS_TINT_R;
        return reboard ? REBOARD_TINT_R : super.tintR();
    }

    @Override
    protected float tintG() {
        if (earlyPerks) return EARLY_PERKS_TINT_GB;
        return reboard ? REBOARD_TINT_G : super.tintG();
    }

    @Override
    protected float tintB() {
        return earlyPerks ? EARLY_PERKS_TINT_GB : super.tintB();
    }
}
