package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps the {@link games.brennan.dungeontrain.registry.effect.PhantomSkiesEffect "Phantom Skies"} marker on a
 * player for as long as the late-run phantoms can spawn on them. The rule is the spawner's own
 * ({@link LatePhantomSpawner#canSpawnOn}), so the warning and the phantoms can't disagree.
 *
 * <p>Indefinite while it holds, and taken off after {@link #OFF_GRACE_POLLS} polls in a row without it, so a
 * step under a tree or through a doorway doesn't make the icon flicker.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PhantomSkiesEffectEvents {

    static final int CHECK_INTERVAL_TICKS = 10;
    /** Consecutive safe polls before the effect comes off (~2 s). */
    static final int OFF_GRACE_POLLS = 4;

    /** Consecutive safe polls of each player still holding the effect. */
    private static final Map<UUID, Integer> OFF_POLLS = new ConcurrentHashMap<>();

    private PhantomSkiesEffectEvents() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % CHECK_INTERVAL_TICKS != 0) return;
        UUID id = player.getUUID();
        if (LatePhantomSpawner.canSpawnOn(player.serverLevel(), player)) {
            OFF_POLLS.remove(id);
            MobEffectInstance current = player.getEffect(ModMobEffects.PHANTOM_SKIES);
            if (current == null || !current.isInfiniteDuration()) {
                player.addEffect(new MobEffectInstance(ModMobEffects.PHANTOM_SKIES,
                    MobEffectInstance.INFINITE_DURATION, 0,
                    true,    // ambient
                    false,   // no particles
                    true));  // show the icon
            }
            return;
        }
        if (!player.hasEffect(ModMobEffects.PHANTOM_SKIES)) {
            OFF_POLLS.remove(id);
            return;
        }
        if (graceOver(OFF_POLLS.merge(id, 1, Integer::sum))) {
            player.removeEffect(ModMobEffects.PHANTOM_SKIES);
            OFF_POLLS.remove(id);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        OFF_POLLS.remove(event.getEntity().getUUID());
    }

    /** Whether {@code safePolls} polls in a row without phantoms is long enough to drop the icon. */
    static boolean graceOver(int safePolls) {
        return safePolls >= OFF_GRACE_POLLS;
    }
}
