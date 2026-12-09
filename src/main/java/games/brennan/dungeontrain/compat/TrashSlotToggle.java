package games.brennan.dungeontrain.compat;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/**
 * The Mods tab's "Trash slot" switch. TrashSlot keeps a per-screen on/off ({@code ContainerSettings.isEnabled})
 * in its own save state, and the modpack seeds it off on the inventory and crafting screens
 * ({@code modpack/overrides/TrashSlotSaveState.default.json}). This flips every screen TrashSlot has a setting
 * for, then saves, so the slot shows (or hides) next time a screen opens. TrashSlot's own Show/Hide key keeps
 * working per screen on top of it.
 *
 * <p>TrashSlot is not a dependency: its classes are reached by name, checked against the pinned
 * TrashSlot 21.1.11 ({@code TrashSlotSaveState.getInstance()}, its private {@code cachedSettings} map,
 * {@code ContainerSettings.isEnabled/setEnabled}, static {@code save()}). If any of that moves in a later
 * TrashSlot, the failure is logged once and the row is greyed out.</p>
 */
public final class TrashSlotToggle {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String MOD_ID = "trashslot";
    private static final String SAVE_STATE = "net.blay09.mods.trashslot.TrashSlotSaveState";

    private static boolean failureLogged;

    private TrashSlotToggle() {}

    /** TrashSlot is installed and its save state can be reached. */
    public static boolean isAvailable() {
        ModList list = ModList.get();
        return list != null && list.isLoaded(MOD_ID) && settings() != null;
    }

    /** ON while the slot is enabled on any screen TrashSlot has a setting for. */
    public static boolean isShown() {
        Map<?, ?> settings = settings();
        if (settings == null) return false;
        try {
            for (Object entry : settings.values()) {
                if ((boolean) entry.getClass().getMethod("isEnabled").invoke(entry)) return true;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            logOnce(e);
        }
        return false;
    }

    /** Show or hide the slot on every screen TrashSlot knows, then save TrashSlot's state. */
    public static void setShown(boolean shown) {
        Map<?, ?> settings = settings();
        if (settings == null) return;
        try {
            for (Object entry : settings.values()) {
                entry.getClass().getMethod("setEnabled", boolean.class).invoke(entry, shown);
            }
            Class.forName(SAVE_STATE).getMethod("save").invoke(null);
            LOGGER.info("[DungeonTrain] Trash slot {} on {} screen(s) from Options > Mods",
                    shown ? "shown" : "hidden", settings.size());
        } catch (ReflectiveOperationException | RuntimeException e) {
            logOnce(e);
        }
    }

    private static Map<?, ?> settings() {
        try {
            Class<?> saveState = Class.forName(SAVE_STATE);
            Method getInstance = saveState.getMethod("getInstance");
            Object instance = getInstance.invoke(null);
            if (instance == null) return null;
            Field field = saveState.getDeclaredField("cachedSettings");
            field.setAccessible(true);
            return (Map<?, ?>) field.get(instance);
        } catch (ClassNotFoundException absent) {
            return null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logOnce(e);
            return null;
        }
    }

    private static void logOnce(Throwable t) {
        if (failureLogged) return;
        failureLogged = true;
        LOGGER.warn("[DungeonTrain] Could not reach TrashSlot's settings; the Mods tab switch is unavailable", t);
    }
}
