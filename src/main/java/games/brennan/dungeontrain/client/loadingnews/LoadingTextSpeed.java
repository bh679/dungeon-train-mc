package games.brennan.dungeontrain.client.loadingnews;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

/**
 * The <b>Loading Text Speed</b> setting: how fast the loading screen's stories and updates play, as a
 * percentage of the normal speed ({@link ClientDisplayConfig#getLoadingTextSpeedPercent()}). Set from
 * the options' slider or from the loading screen itself ({@link SpeedHover}); {@link LoadingTextClock}
 * plays the text at it, so a change shows at once.
 */
public final class LoadingTextSpeed {

    private static final int STEP = 25;

    private LoadingTextSpeed() {}

    /** One step faster ({@code direction} above 0) or slower, saved. Stays put at either end. */
    public static void step(int direction) {
        ClientDisplayConfig.setLoadingTextSpeedPercent(
                next(ClientDisplayConfig.getLoadingTextSpeedPercent(), direction));
    }

    /** The next step from {@code percent}, landing on a slider notch even from a hand-edited value. */
    static int next(int percent, int direction) {
        int notch = direction > 0 ? Math.floorDiv(percent, STEP) + 1 : Math.ceilDiv(percent, STEP) - 1;
        return ClientDisplayConfig.clampLoadingTextSpeed(notch * STEP);
    }

    /** "1×", "1.5×", "0.75×": not a percentage, since the loading percentage sits right above it. */
    static String label(int percent) {
        String hundredths = String.format(java.util.Locale.ROOT, "%d.%02d", percent / 100, percent % 100);
        return hundredths.replaceAll("\\.?0+$", "") + "×";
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
