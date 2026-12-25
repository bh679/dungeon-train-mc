package games.brennan.dungeontrain.client.loadingnews;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

/**
 * The <b>Loading Text Speed</b> setting: how fast the loading screen's stories and updates play, as a
 * percentage of the normal speed ({@link ClientDisplayConfig#getLoadingTextSpeedPercent()}). Each line's
 * time is scaled once, when a login's story or changelog is picked, so a change applies from the next
 * loading screen and a line never jumps while it is being read.
 */
public final class LoadingTextSpeed {

    private static final int STEP = 25;

    private LoadingTextSpeed() {}

    /** How long a line that normally stays up {@code normalMs} stays up at the player's speed. */
    public static long scale(long normalMs) {
        return scale(normalMs, ClientDisplayConfig.getLoadingTextSpeedPercent());
    }

    /** {@code normalMs} at {@code percent} speed: 200 halves it, 50 doubles it. Never below 1 ms. */
    static long scale(long normalMs, int percent) {
        return Math.max(1L, normalMs * 100L / ClientDisplayConfig.clampLoadingTextSpeed(percent));
    }

    /** The settings row's slider, reading only "125%": the row already names the setting. */
    public static OptionInstance<Integer> slider() {
        return new OptionInstance<>(
                "gui.dungeontrain.options.loading_text_speed",
                OptionInstance.noTooltip(),
                (caption, notch) -> Component.literal(notch * STEP + "%"), // a unit, not prose
                new OptionInstance.IntRange(ClientDisplayConfig.MIN_LOADING_TEXT_SPEED / STEP,
                        ClientDisplayConfig.MAX_LOADING_TEXT_SPEED / STEP),
                Math.round(ClientDisplayConfig.getLoadingTextSpeedPercent() / (float) STEP),
                notch -> ClientDisplayConfig.setLoadingTextSpeedPercent(notch * STEP));
    }
}
