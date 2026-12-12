package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.perks.EngineStarDetails;
import games.brennan.dungeontrain.perks.PerksGate;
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
    /** The star (or, with none, the class) the bar last showed, kept through the fade-out. */
    private static String shown;
    private static String shownClass;
    private static boolean shownKept;

    private EngineStarHud() {}

    @SubscribeEvent
    public static void onRegisterLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.EXPERIENCE_LEVEL, LAYER, EngineStarHud::render);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        // as the menu: a looked-at star, else a looked-at class, else the kept star, else the kept class
        // a kept star or class shows only while its Engine Star is near and faced (EngineStarKeep)
        boolean inView = EngineStarClient.keptInView();
        EngineStarClient.Target hovered = EngineStarClient.hovered(), selected = inView ? EngineStarClient.selected() : null;
        EngineStarClient.ClassTarget hoveredClass = EngineStarClient.hoveredClass(),
            keptClass = inView ? EngineStarClient.selectedClass() : null;
        EngineStarClient.Target t = hovered;
        String cls = null;
        if (t == null && hoveredClass != null) cls = hoveredClass.classId();
        else if (t == null && selected != null) t = selected;
        else if (t == null && keptClass != null) cls = keptClass.classId();
        boolean show = mc.screen == null && !EngineStarIndex.isEmpty() && PerksGate.isOnClient() && (t != null && EngineStarDetails.shows(t.perkId()) || cls != null);
        if (show) {
            shown = t == null ? null : t.perkId();
            shownClass = t == null ? cls : null;
            shownKept = t != null && t.equals(selected);
        }
        long now = Util.getMillis();
        long dt = lastMs < 0 ? 0 : Math.min(250, now - lastMs);
        lastMs = now;
        double d = dt / (double) FADE_MS;
        fade = show ? Math.min(1.0, fade + d) : Math.max(0.0, fade - d);
        if (fade <= 0.0 || shown == null && shownClass == null || mc.options.hideGui) return;
        EngineStarDetails.render(g, g.guiWidth(), g.guiHeight(), shown, shownKept, shownClass, fade,
            delta.getGameTimeDeltaPartialTick(false));
    }
}
