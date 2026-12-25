package games.brennan.dungeontrain.client.videotools;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.ToastAddEvent;
import net.neoforged.neoforge.client.extensions.common.IClientMobEffectExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

import java.util.Set;

/**
 * The clean HUD for filming: chat, debug text, popups and the Free Play / Test icons are not drawn,
 * while the hotbar, hearts, crosshair, boss bars and every other effect icon stay. F1 is the vanilla
 * way to clear the screen, but it takes the hotbar with it.
 *
 * <p>Most of it is whole HUD layers, cancelled here by name. Four things draw elsewhere and ask
 * {@link #isOn()} themselves: the dev read-out ({@code VersionHudOverlay#isDrawing}, so the F3+4 panel
 * stacking under it stays in agreement), the "translated" chat label ({@code LiveChatTranslatedPill}),
 * advancement cards ({@code ClientAdvancementsCardGateMixin}) and Jade's tooltip ({@code compat.jade.CleanHudJadeClient}).</p>
 *
 * <p>Never saved, and off again on leaving the world: a player who pressed the key by accident must not
 * be left without chat for good. An opened chat box draws itself as usual, so commands can be typed.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class CleanHud {

    private static final String PLAYER_MOB = "playermob";

    private static final Set<ResourceLocation> HIDDEN_LAYERS = Set.of(
        VanillaGuiLayers.CHAT,
        VanillaGuiLayers.DEBUG_OVERLAY,
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "train_debug_hud"),
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "shader_diagnostics_hud"),
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "wind_debug_hud"),
        ResourceLocation.fromNamespaceAndPath(PLAYER_MOB, "version_hud"));

    private static volatile boolean on;

    private CleanHud() {}

    public static boolean isOn() {
        return on;
    }

    /** Flip it. Popups already on screen go too, so the shot is clean at once. */
    static boolean toggle() {
        on = !on;
        if (on) Minecraft.getInstance().getToasts().clear();
        return on;
    }

    static boolean hidesLayer(ResourceLocation layer) {
        return HIDDEN_LAYERS.contains(layer);
    }

    /** Normal priority: the Live Eye reads its frame off the chat layer's event at the highest one. */
    @SubscribeEvent
    public static void onRenderLayer(RenderGuiLayerEvent.Pre event) {
        if (on && hidesLayer(event.getName())) event.setCanceled(true);
    }

    /** Dropped rather than held back, so turning this off doesn't release a queue of old popups. */
    @SubscribeEvent
    public static void onToast(ToastAddEvent event) {
        if (on) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        on = false;
    }

    /** Only the two icons about the run's status. The inventory still lists both. */
    @SubscribeEvent
    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        event.registerMobEffect(new IClientMobEffectExtensions() {
            @Override
            public boolean isVisibleInGui(MobEffectInstance instance) {
                return !on;
            }
        }, ModMobEffects.FREE_PLAY.get(), ModMobEffects.TEST_MODE.get(), ModMobEffects.SERVER_TEST.get());
    }
}
