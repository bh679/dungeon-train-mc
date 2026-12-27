package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.slf4j.Logger;

import java.nio.file.Path;

/**
 * One-shot: the first time <b>Iris</b> is present, clear its "Reload Shaders" key (default R), so a
 * stray press never reloads the shader pack mid-ride. A player who wants the key can bind it again
 * in Controls, to R or anything else, and it stays through every later update. Iris' other keys
 * (toggle shaders, shader pack selection) are left alone.
 *
 * <p>Found by mapping name, not by class, through {@link OneShotKeybindUnbind}, which writes a
 * marker so a later rebind is never overridden.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class IrisReloadKeybindDefault {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The mapping name Iris registers in {@code Iris.onEarlyInitialize}. */
    private static final String RELOAD_KEY_NAME = "iris.keybind.reload";

    private static final Path MARKER =
        FMLPaths.CONFIGDIR.get().resolve(DungeonTrain.MOD_ID).resolve("iris_reload_keybind_defaulted.marker");

    /** Guards against re-running every time the title screen re-inits within a session. */
    private static boolean checkedThisSession = false;

    private IrisReloadKeybindDefault() {}

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (checkedThisSession) return;
        if (!(event.getScreen() instanceof TitleScreen)) return;
        checkedThisSession = true;
        try {
            OneShotKeybindUnbind.unbindOnce(OneShotKeybindUnbind.exactly(RELOAD_KEY_NAME), MARKER, "Iris");
        } catch (Throwable t) {
            LOGGER.error("[DungeonTrain] Iris reload keybind default failed, leaving keybinds untouched", t);
        }
    }
}
