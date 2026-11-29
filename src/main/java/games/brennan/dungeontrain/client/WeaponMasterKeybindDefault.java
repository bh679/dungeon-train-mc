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
 * One-shot: the first time <b>YDM's Weapon Master</b> is present, clear its settings-screen key
 * (default V). DT ships it unbound; a player who wants the screen can bind it in Controls and it works
 * as the mod intends. {@link WeaponMasterCreativeKeyGate} still holds the key back in Creative should
 * a player rebind it to V, the editor's template-blocks key.
 *
 * <p>Found by mapping name, not by class, through {@link OneShotKeybindUnbind}, which writes a
 * marker so a later rebind is never overridden.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class WeaponMasterKeybindDefault {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Path MARKER =
        FMLPaths.CONFIGDIR.get().resolve(DungeonTrain.MOD_ID).resolve("weaponmaster_keybind_defaulted.marker");

    /** Guards against re-running every time the title screen re-inits within a session. */
    private static boolean checkedThisSession = false;

    private WeaponMasterKeybindDefault() {}

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (checkedThisSession) return;
        if (!(event.getScreen() instanceof TitleScreen)) return;
        checkedThisSession = true;
        try {
            OneShotKeybindUnbind.unbindOnce(
                OneShotKeybindUnbind.exactly(WeaponMasterCreativeKeyGate.KEY_NAME), MARKER, "YDM's Weapon Master");
        } catch (Throwable t) {
            LOGGER.error("[DungeonTrain] Weapon Master keybind default failed, leaving keybinds untouched", t);
        }
    }
}
