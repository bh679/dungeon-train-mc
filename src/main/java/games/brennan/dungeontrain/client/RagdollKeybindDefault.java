package games.brennan.dungeontrain.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Keeps <b>Sable: Ragdolls</b>' "Ragdoll" key (default H), which lets a player ragdoll themself,
 * in line with the Options &gt; Dungeon Train &gt; Mods switch ({@link ClientDisplayConfig#isRagdollKeyEnabled()}).
 * Off by default: the key stays unassigned, and is cleared again at the title screen if anything
 * (Controls' Reset All, an old {@code options.txt}) brought it back. On assigns the mod's default key
 * if none is set. The bodies DT spawns on death ({@code ship.sable.DeathBodyRagdoll}) do not use the key.
 *
 * <p>Assigning or clearing the key in Controls moves the switch with it, so the two never disagree.
 * Found by mapping name, never by class, so Sable: Ragdolls stays a soft reference.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class RagdollKeybindDefault {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The mapping name Sable: Ragdolls registers in {@code RagdollKeybinds}. */
    static final String RAGDOLL_KEY_NAME = "key.sable_player_ragdoll.ragdoll";

    /**
     * Written by the one-shot unbind this class used to do (#2906). If it is there and the key is
     * bound, the player bound it on purpose since, so the switch starts on for them.
     */
    private static final Path LEGACY_MARKER =
        FMLPaths.CONFIGDIR.get().resolve(DungeonTrain.MOD_ID).resolve("ragdoll_keybind_defaulted.marker");

    /** Guards against re-running every time the title screen re-inits within a session. */
    private static boolean checkedThisSession = false;

    private RagdollKeybindDefault() {}

    /** The Ragdoll key, or null when Sable: Ragdolls is not installed. */
    @Nullable
    static KeyMapping mapping() {
        for (KeyMapping mapping : Minecraft.getInstance().options.keyMappings) {
            if (RAGDOLL_KEY_NAME.equals(mapping.getName())) return mapping;
        }
        return null;
    }

    /** Whether Sable: Ragdolls' key exists at all. */
    public static boolean isInstalled() {
        return mapping() != null;
    }

    /** The options switch: store it, then assign (on) or clear (off) the key. */
    public static void setEnabled(boolean on) {
        ClientDisplayConfig.setRagdollKeyEnabled(on);
        try {
            apply(on);
        } catch (Throwable t) {
            LOGGER.error("[DungeonTrain] Could not {} the Ragdoll key", on ? "assign" : "clear", t);
        }
    }

    /** Clear the key (off), or give it the mod's default when it has none (on). */
    private static void apply(boolean on) {
        KeyMapping mapping = mapping();
        if (mapping == null) return;
        if (on == !mapping.isUnbound()) return; // already matches
        mapping.setKey(on ? mapping.getDefaultKey() : InputConstants.UNKNOWN);
        KeyMapping.resetMapping();
        Minecraft.getInstance().options.save();
        LOGGER.info("[DungeonTrain] Ragdoll key {}", on ? "assigned its default" : "cleared");
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (checkedThisSession) return;
        if (!(event.getScreen() instanceof TitleScreen)) return;
        if (!ClientDisplayConfig.isLoaded()) return;
        checkedThisSession = true;
        try {
            KeyMapping mapping = mapping();
            if (mapping == null) return; // not installed: keep the legacy marker for a later install
            migrateLegacyMarker(mapping);
            apply(ClientDisplayConfig.isRagdollKeyEnabled());
        } catch (Throwable t) {
            LOGGER.error("[DungeonTrain] Ragdoll key check failed, leaving keybinds untouched", t);
        }
    }

    private static void migrateLegacyMarker(KeyMapping mapping) throws Exception {
        if (!Files.exists(LEGACY_MARKER)) return;
        if (!mapping.isUnbound()) {
            ClientDisplayConfig.setRagdollKeyEnabled(true);
            LOGGER.info("[DungeonTrain] Ragdoll key was bound by the player: switch starts on");
        }
        Files.deleteIfExists(LEGACY_MARKER);
    }

    /** Leaving Controls: the switch follows whatever the player did to the key there. */
    @SubscribeEvent
    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (!(event.getScreen() instanceof KeyBindsScreen)) return;
        if (!ClientDisplayConfig.isLoaded()) return;
        KeyMapping mapping = mapping();
        if (mapping == null) return;
        boolean bound = !mapping.isUnbound();
        if (bound != ClientDisplayConfig.isRagdollKeyEnabled()) {
            ClientDisplayConfig.setRagdollKeyEnabled(bound);
        }
    }
}
