package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.client.ClientOptionsTab;
import games.brennan.dungeontrain.config.LiveFeedClientConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;

/**
 * The "Live viewer hidden" chat line, once each time a TV or Live Eye goes on while the pinned viewer ({@link LiveHeadViewer}) is switched off. The hotkey remembers "off" for good,
 * so without this a TV on the head looks broken.
 *
 * <p>Joining a world with one already on counts as putting it on. The line waits until no screen is
 * open, so the inventory never covers it. Ticked by {@link LiveHeadViewerHotkey}.</p>
 */
final class LiveHeadViewerHint {

    /**
     * How long the head must be bare before the next TV counts as newly put on. Respawns, dimension
     * changes and a Live Eye turning into a TV can leave the slot empty for a moment.
     */
    static final int BARE_TICKS = 20;

    /** {@code bareTicks}: ticks since a viewer hat was last seen; {@code pending}: the line is still to be shown. */
    record State(int bareTicks, boolean pending) {
        static final State START = new State(BARE_TICKS, false);
    }

    /** The next state, and whether to show the line now. */
    record Step(State state, boolean show) {}

    private static State state = State.START; // client thread

    private LiveHeadViewerHint() {}

    /** One tick. {@code hidden}: the viewer is off although feeds may play. Pure. */
    static Step step(State s, boolean wearing, boolean hidden, boolean screenOpen) {
        if (!wearing) return new Step(new State(Math.min(BARE_TICKS, s.bareTicks() + 1), s.pending()), false);
        boolean putOn = s.bareTicks() >= BARE_TICKS;
        boolean due = hidden && (putOn || s.pending());
        return new Step(new State(0, due && screenOpen), due && !screenOpen);
    }

    static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            state = State.START;
            return;
        }
        boolean hidden = LiveFeedClientConfig.viewingEnabled() && !LiveFeedClientConfig.headViewerEnabled();
        Step next = step(state, LiveHeadViewer.isViewerHat(mc.player.getItemBySlot(EquipmentSlot.HEAD)), hidden, mc.screen != null);
        state = next.state();
        if (next.show()) mc.player.displayClientMessage(line(LiveHeadViewerHotkey.KEY), false);
    }

    /** Names the player's own key (left out when unbound) and links the Options row that shows the viewer. */
    private static Component line(KeyMapping key) {
        Component path = LiveOptionsCommand.pathLink("chat.dungeontrain.live.viewer_hidden.path",
            ClientOptionsTab.STREAM, ClientOptionsTab.Row.HEAD_VIEWER);
        return (key.isUnbound() ? Component.translatable("chat.dungeontrain.live.viewer_hidden_no_key", path)
            : Component.translatable("chat.dungeontrain.live.viewer_hidden", key.getTranslatedKeyMessage(), path))
            .withStyle(ChatFormatting.GRAY);
    }
}
