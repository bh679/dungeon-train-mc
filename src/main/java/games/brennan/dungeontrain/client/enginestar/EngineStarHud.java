package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.perks.EngineStarDetails;
import net.minecraft.Util;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * The details bar over the hotbar while an Engine Star's star is looked at (or kept by a first click),
 * fading in and out like the constellation carpet's.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class EngineStarHud {

    private static final ResourceLocation LAYER =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "engine_star_details_bar");
    /** How long the bar takes to fade in or out. */
    static final long FADE_MS = 180;

    private static double fade;
    private static long lastMs = -1;
    /** The star the bar last showed, kept through the fade-out. */
    private static String shown;
    private static boolean shownKept;

    private EngineStarHud() {}

    @SubscribeEvent
    public static void onRegisterLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.EXPERIENCE_LEVEL, LAYER, EngineStarHud::render);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        EngineStarClient.Target hovered = EngineStarClient.hovered(), selected = EngineStarClient.selected();
        EngineStarClient.Target t = hovered != null ? hovered : selected;
        boolean show = mc.screen == null && t != null && EngineStarDetails.shows(t.perkId());
        if (show) {
            shown = t.perkId();
            shownKept = t.equals(selected);
        }
        long now = Util.getMillis();
        long dt = lastMs < 0 ? 0 : Math.min(250, now - lastMs);
        lastMs = now;
        double d = dt / (double) FADE_MS;
        fade = show ? Math.min(1.0, fade + d) : Math.max(0.0, fade - d);
        if (fade <= 0.0 || shown == null || mc.options.hideGui) return;
        EngineStarDetails.render(g, g.guiWidth(), g.guiHeight(), shown, shownKept, fade,
            delta.getGameTimeDeltaPartialTick(false));
    }
}
