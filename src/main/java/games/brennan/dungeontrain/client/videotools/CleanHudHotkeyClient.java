package games.brennan.dungeontrain.client.videotools;

import com.mojang.blaze3d.platform.InputConstants;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.VariantHotkeyClient;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

/**
 * "H" flips the {@link CleanHud}. Both ways say so on the action bar: the line fades in a few seconds,
 * and without it an accidental press would just look like chat had broken.
 *
 * <p>The inner tick class has a unique simple name: NeoForge silently dedupes inner
 * {@code @EventBusSubscriber} classes that share one (see {@code ContainerHotkeyClient}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class CleanHudHotkeyClient {

    static final KeyMapping KEY = new KeyMapping(
        "key." + DungeonTrain.MOD_ID + ".clean_hud",
        InputConstants.Type.KEYSYM,
        InputConstants.KEY_H,
        VariantHotkeyClient.CATEGORY
    );

    private CleanHudHotkeyClient() {}

    @SubscribeEvent
    public static void onRegister(RegisterKeyMappingsEvent event) {
        event.register(KEY);
    }

    @EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
    public static final class CleanHudTickWatcher {

        private CleanHudTickWatcher() {}

        /** Drain every queued press first, so presses made behind a screen are not banked. */
        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            boolean pressed = false;
            while (KEY.consumeClick()) pressed = true;
            Minecraft mc = Minecraft.getInstance();
            if (!pressed || mc.player == null || mc.screen != null) return;
            mc.player.displayClientMessage(CleanHud.toggle()
                ? Component.translatable("gui.dungeontrain.clean_hud.on", KEY.getTranslatedKeyMessage())
                : Component.translatable("gui.dungeontrain.clean_hud.off"), true);
        }
    }
}
