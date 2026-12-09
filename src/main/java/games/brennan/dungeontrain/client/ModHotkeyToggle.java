package games.brennan.dungeontrain.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.settings.KeyModifier;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * The Mods tab's hotkey switches for other mods' keys that Dungeon Train ships unbound
 * ({@link TrashSlotKeybindDefault}, {@link WeaponMasterKeybindDefault}).
 * ON puts each key back on the mod's own default, OFF clears it. The state is read from the keys
 * themselves, so a key the player bound in Controls shows as ON.
 *
 * <p>Keys are found by {@link KeyMapping} name, never by class, so every target stays a soft
 * reference: with the mod absent, nothing matches and the row is greyed out.</p>
 */
public final class ModHotkeyToggle {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** One mod's keys, by name. */
    public enum Target {
        /** All four of TrashSlot's keys: Show/Hide, Lock/Unlock, Delete Item, Delete All. */
        TRASH_SLOT("key.trashslot.", true),
        /** YDM's Weapon Master's settings-screen key (default V); still held back in Creative. */
        WEAPON_MASTER(WeaponMasterCreativeKeyGate.KEY_NAME, false);

        private final String name;
        private final boolean prefix;

        Target(String name, boolean prefix) {
            this.name = name;
            this.prefix = prefix;
        }

        /** Whether {@code mappingName} is one of this target's keys. */
        public boolean matches(String mappingName) {
            return mappingName != null && (prefix ? mappingName.startsWith(name) : mappingName.equals(name));
        }
    }

    private ModHotkeyToggle() {}

    private static List<KeyMapping> keys(Target target) {
        List<KeyMapping> out = new ArrayList<>();
        for (KeyMapping mapping : Minecraft.getInstance().options.keyMappings) {
            if (target.matches(mapping.getName())) out.add(mapping);
        }
        return out;
    }

    /** Whether the mod's keys exist at all, i.e. the mod is installed. */
    public static boolean isInstalled(Target target) {
        return !keys(target).isEmpty();
    }

    /** ON while any of the mod's keys is bound. */
    public static boolean isBound(Target target) {
        for (KeyMapping mapping : keys(target)) {
            if (!mapping.isUnbound()) return true;
        }
        return false;
    }

    /** Bind every key to the mod's own default, modifier included ({@code on}) or clear them all, then save the options. */
    public static void set(Target target, boolean on) {
        List<KeyMapping> mappings = keys(target);
        if (mappings.isEmpty()) return;
        for (KeyMapping mapping : mappings) {
            // Modifier too: TrashSlot's Delete All defaults to Shift+Delete.
            if (on) {
                mapping.setToDefault();
            } else {
                mapping.setKeyModifierAndCode(KeyModifier.NONE, InputConstants.UNKNOWN);
            }
        }
        KeyMapping.resetMapping();
        Minecraft.getInstance().options.save();
        LOGGER.info("[DungeonTrain] {} keys {} from Options > Mods", target, on ? "bound to defaults" : "cleared");
    }
}
