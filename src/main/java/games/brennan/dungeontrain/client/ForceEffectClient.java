package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.wind.WindFeel;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Shows "Windswept" while the wind is strong enough to move the local player and "Gravity Well" while a sphere is pulling them.
 * Both forces are worked out on this client (player movement is client-authoritative), so the icons are put on
 * here too, with no packet: the server never holds these effects.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ForceEffectClient {

    private static int windLeft = 0;
    private static int gravityLeft = 0;

    private ForceEffectClient() {}

    /** Last, so this tick's wind ({@link WindFeel}) and pull ({@link SphereGravityClient}) are already in. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.isPaused()) return;
        windLeft = EffectGrace.next(windLeft, WindFeel.movesYou());
        gravityLeft = EffectGrace.next(gravityLeft, !SphereGravityClient.lastPull().isZero());
        show(player, ModMobEffects.WINDSWEPT, windLeft > 0);
        show(player, ModMobEffects.GRAVITY_WELL, gravityLeft > 0);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        windLeft = 0;
        gravityLeft = 0;
    }

    /** Checked against the player's real effects each tick: a respawn or dimension change is a new player. */
    private static void show(LocalPlayer player, Holder<MobEffect> effect, boolean on) {
        if (on == player.hasEffect(effect)) return;
        if (on) {
            player.forceAddEffect(new MobEffectInstance(effect, MobEffectInstance.INFINITE_DURATION, 0,
                    true,    // ambient
                    false,   // no particles
                    true),   // show the icon
                    null);
        } else {
            player.removeEffectNoUpdate(effect);
        }
    }
}
