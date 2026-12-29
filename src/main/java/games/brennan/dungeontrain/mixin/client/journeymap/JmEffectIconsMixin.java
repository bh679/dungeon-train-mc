package games.brennan.dungeontrain.mixin.client.journeymap;

import com.mojang.blaze3d.platform.Window;
import games.brennan.dungeontrain.client.EffectIconRow;
import games.brennan.dungeontrain.client.live.HudEffectsBelowViewer;
import games.brennan.dungeontrain.compat.journeymap.JourneyMapRadarLock;
import journeymap.client.JourneymapClient;
import journeymap.client.properties.MiniMapProperties;
import journeymap.client.ui.UIManager;
import journeymap.client.ui.minimap.DisplayVars;
import net.minecraft.client.Minecraft;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.phys.Vec2;
import net.neoforged.neoforge.client.extensions.common.IClientMobEffectExtensions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps the status-effect icons on screen when JourneyMap's map is on the left. JourneyMap's "Move Effect
 * Icons" (on by default) slides them to the map's left edge, which is off the screen for a map in a left
 * corner. {@code getPotionEffectsLocation} works that move out for the HUD and for JourneyMap's position
 * editor (JourneyMap 6.0.9); it is dropped only when {@link EffectIconRow#ignoreMove} says so. Icons the
 * player placed by hand, and the "Reverse" layout (which grows right), are left alone.
 */
@Pseudo
@Mixin(targets = "journeymap.client.ui.minimap.Effect", remap = false)
public abstract class JmEffectIconsMixin {

    @Inject(method = "getPotionEffectsLocation()Lnet/minecraft/world/phys/Vec2;", at = @At("RETURN"),
        cancellable = true, require = 0, remap = false)
    private void dungeontrain$keepIconsOnScreen(CallbackInfoReturnable<Vec2> cir) {
        try {
            Vec2 move = cir.getReturnValue();
            if (move == null || move.x >= 0) return;
            MiniMapProperties props = JourneymapClient.getInstance().getActiveMiniMapProperties();
            if (!Integer.valueOf(0).equals(JourneyMapRadarLock.value(props.effectTranslateX))
                || !Integer.valueOf(0).equals(JourneyMapRadarLock.value(props.effectTranslateY))) return;
            if (Boolean.TRUE.equals(JourneyMapRadarLock.value(props.effectReversed))) return;
            Minecraft mc = Minecraft.getInstance();
            DisplayVars map = UIManager.INSTANCE.getMiniMap().getDisplayVars();
            if (mc.player == null || map == null) return;

            int good = 0;
            int bad = 0;
            for (MobEffectInstance effect : mc.player.getActiveEffects()) {
                if (!effect.showIcon() || !IClientMobEffectExtensions.of(effect).isVisibleInGui(effect)) continue;
                if (effect.getEffect().value().isBeneficial()) good++;
                else bad++;
            }
            if (good + bad == 0) return;

            // JourneyMap places the map in window units, which are not framebuffer pixels on a Retina screen.
            Window window = mc.getWindow();
            float sx = window.getGuiScaledWidth() / (float) window.getScreenWidth();
            float sy = window.getGuiScaledHeight() / (float) window.getScreenHeight();
            EffectIconRow.Area mapArea = new EffectIconRow.Area(map.textureX * sx, map.textureY * sy,
                (map.textureX + map.minimapWidth) * sx, (map.textureY + map.minimapHeight) * sy);
            EffectIconRow.Area normal = EffectIconRow.normal(window.getGuiScaledWidth(), good, bad,
                Boolean.TRUE.equals(JourneyMapRadarLock.value(props.effectVertical)));
            if (EffectIconRow.ignoreMove(normal, mapArea, move.x,
                    HudEffectsBelowViewer.shiftX(), HudEffectsBelowViewer.shiftY())) {
                cir.setReturnValue(Vec2.ZERO);
            }
        } catch (Throwable ignored) {
            // Icon placement only: anything unexpected leaves JourneyMap's own position standing.
        }
    }
}
