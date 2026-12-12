package games.brennan.dungeontrain.compat.jei;

import com.mojang.logging.LogUtils;
import mezz.jei.common.Internal;
import mezz.jei.common.config.IClientToggleState;
import org.slf4j.Logger;

/**
 * Switches Just Enough Items' item-list and bookmark overlays on or off. JEI has no public switch for
 * them, so this reaches its in-memory toggle state ({@code mezz.jei.common.Internal}): the same state
 * its own Ctrl+O key flips. Names JEI classes, so only {@link JeiGate} calls it, and only with JEI loaded.
 *
 * <p>Internal API: checked against the pinned JEI (19.39.0.372). If a later JEI moves it, the failure
 * is logged once and JEI simply stays visible.</p>
 */
final class JeiToggle {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean failureLogged;

    private JeiToggle() {}

    /** Overlays on ({@code shown}) or off. Before JEI's runtime is up there is nothing to switch; that is fine. */
    static void apply(boolean shown) {
        try {
            IClientToggleState state = Internal.getClientToggleState();
            if (state.isOverlayEnabled() != shown) state.toggleOverlayEnabled();
            if (state.isBookmarkOverlayEnabled() != shown) state.setBookmarkEnabled(shown);
        } catch (IllegalStateException | NullPointerException notReady) {
            // JEI's runtime is not started yet: onRuntimeAvailable applies the setting when it is.
        } catch (LinkageError | RuntimeException e) {
            if (!failureLogged) {
                failureLogged = true;
                LOGGER.warn("[DungeonTrain] Could not switch JEI's overlays; JEI stays as it is", e);
            }
        }
    }
}
