package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Keeps the {@link games.brennan.dungeontrain.registry.effect.TributeRoomEffect "Tribute Room"} marker on a
 * player for as long as they are visiting their own Tribute Room ({@link TributeRoomVisitSessions}), and takes
 * it off at the first poll after the visit ends. A visit does not survive a restart, so one left on a saved
 * player comes off at their first poll too.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TributeRoomEffectEvents {

    static final int CHECK_INTERVAL_TICKS = 10;

    private TributeRoomEffectEvents() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % CHECK_INTERVAL_TICKS != 0) return;
        if (!TributeRoomVisitSessions.isVisiting(player.getUUID())) {
            if (player.hasEffect(ModMobEffects.TRIBUTE_ROOM)) player.removeEffect(ModMobEffects.TRIBUTE_ROOM);
            return;
        }
        MobEffectInstance current = player.getEffect(ModMobEffects.TRIBUTE_ROOM);
        if (current == null || !current.isInfiniteDuration()) {
            player.addEffect(new MobEffectInstance(ModMobEffects.TRIBUTE_ROOM,
                MobEffectInstance.INFINITE_DURATION, 0,
                true,    // ambient
                false,   // no particles
                true));  // show the icon
        }
    }
}
