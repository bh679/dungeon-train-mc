package games.brennan.dungeontrain.perks.effects.warlock;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.effects.MobTargets;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mobs blinded by a thrown nether brick ({@link WarlockPerks#THROWABLES}). Vanilla's Blindness does nothing
 * to a mob, so while it lasts the mob lets go of, and can't pick, any target further than
 * {@link WarlockPerks#BLIND_REACH} from its body. It stays angry, so it takes up the chase again after.
 *
 * <p>The mob is marked in its persistent data ({@link #TAG}), so Blindness from anywhere else changes
 * nothing, and the mark goes when the effect does. Loaded ones are also in {@link #ACTIVE} for the tick
 * pass, for a target that walks out of reach and mobs that skip {@link LivingChangeTargetEvent}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class BlindedMobs {

    private static final String TAG = "dungeontrain:blinded";

    /** Blinded mob UUID to its level, for the tick pass. */
    private static final Map<UUID, ServerLevel> ACTIVE = new ConcurrentHashMap<>();

    private BlindedMobs() {}

    /** Blinds {@code mob} for {@code ticks}. Never a boss. */
    static void blind(ServerLevel level, Mob mob, ServerPlayer thrower, int ticks) {
        if (BossBarMobs.isBoss(mob)) return;
        mob.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, ticks), thrower);
        if (!mob.hasEffect(MobEffects.BLINDNESS)) return; // immune
        mob.getPersistentData().putBoolean(TAG, true);
        ACTIVE.put(mob.getUUID(), level);
        loseSight(mob);
    }

    private static boolean isBlinded(LivingEntity mob) {
        return mob.hasEffect(MobEffects.BLINDNESS) && mob.getPersistentData().getBoolean(TAG);
    }

    private static boolean outOfReach(LivingEntity mob, LivingEntity target) {
        return !WarlockPerks.blindCanTarget(mob.getBoundingBox().distanceToSqr(target.position()));
    }

    private static void loseSight(Mob mob) {
        LivingEntity target = MobTargets.current(mob);
        if (target != null && outOfReach(mob, target)) MobTargets.letGo(mob, target);
    }

    @SubscribeEvent
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        LivingEntity mob = event.getEntity();
        LivingEntity next = event.getNewAboutToBeSetTarget();
        if (next == null || mob.level().isClientSide || !isBlinded(mob)) return;
        if (outOfReach(mob, next)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE.isEmpty()) return;
        for (Map.Entry<UUID, ServerLevel> e : Map.copyOf(ACTIVE).entrySet()) {
            if (!(e.getValue().getEntity(e.getKey()) instanceof Mob mob) || !mob.isAlive()) {
                ACTIVE.remove(e.getKey()); // unloaded keeps its mark and rejoins on load; dead is done
            } else if (!isBlinded(mob)) {
                mob.getPersistentData().remove(TAG);
                ACTIVE.remove(e.getKey());
            } else {
                loseSight(mob);
            }
        }
    }

    /** A blinded mob loaded back from disk, or through a portal, rejoins the tick pass. */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof Mob mob)) return;
        if (mob.getPersistentData().contains(TAG)) ACTIVE.put(mob.getUUID(), level);
    }

    /** Holds levels: let a closed world (singleplayer) go. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ACTIVE.clear();
    }
}
