package games.brennan.dungeontrain.perks.effects.trader;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.Perks;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Persuade Enemy ({@link PersuadeEnemy}), server side: using a gift a mob likes on it while it is after
 * you spends one and distracts it. Until the time runs out it can't target you or hurt you; hitting it
 * ends that at once, and another gift starts the time again. Other players are not covered.
 *
 * <p>The mob carries who it is distracted from, and until when, in its persistent data ({@link #TAG}:
 * player UUID to end time), so it survives a save and several players can each distract it. Loaded ones
 * are also in {@link #ACTIVE} for the tick pass, which keeps them calm: some mobs (the Warden) take
 * a target without asking {@link LivingChangeTargetEvent}.</p>
 *
 * <p>A mob that is not after you is left to vanilla, so calm piglins still barter and calm wolves still
 * take meat as wolves do.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PersuadeEnemyEvents {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String TAG = "dungeontrain:persuaded";
    private static final int PARTICLES_EVERY = 20;
    private static final int GIFT_HEARTS = 7;

    /** Distracted mob UUID to its level, for the tick pass. */
    private static final Map<UUID, ServerLevel> ACTIVE = new ConcurrentHashMap<>();

    private PersuadeEnemyEvents() {}

    // ---------------- giving ----------------

    /** Ahead of Good Gifter: an angry wolf is distracted, not tamed. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof Mob mob) || !mob.isAlive()) return;
        Player player = event.getEntity();
        ItemStack stack = event.getItemStack();
        if (!PersuadeGifts.likes(mob.getType(), stack)) return;
        int rank = Perks.rank(player, PersuadeEnemy.ID);
        if (rank <= 0) return;
        if (player instanceof ServerPlayer server) {
            long now = now(server.server);
            if (!isAfter(mob, server) && !isDistracted(mob, server, now)) return;
            give(server, mob, stack, rank, now);
        } else if (!mayBeHostile(mob)) {
            return;
        }
        // The client can't see whom a mob is after, so it always stops here: going on would also eat,
        // throw or blow the gift. The server still runs vanilla's own interaction when it isn't a gift.
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /** What the client can tell: an enemy, or a neutral mob showing its anger. */
    private static boolean mayBeHostile(Mob mob) {
        return mob instanceof Enemy || mob.isAggressive() || mob instanceof NeutralMob neutral && neutral.isAngry();
    }

    private static void give(ServerPlayer player, Mob mob, ItemStack stack, int rank, long now) {
        long ticks = PersuadeEnemy.ticks(rank, mob.getHealth());
        LOGGER.debug("[DT-Perks] persuade-enemy rank {}: {} gave {} to {} for {} t", rank,
            player.getScoreboardName(), stack.getItem(), mob.getType(), ticks);
        stack.consume(1, player);
        CompoundTag tag = mob.getPersistentData().getCompound(TAG).copy();
        tag.putLong(player.getStringUUID(), now + ticks);
        mob.getPersistentData().put(TAG, tag);
        ServerLevel level = player.serverLevel();
        ACTIVE.put(mob.getUUID(), level);
        calm(mob, player);
        mob.playSound(SoundEvents.GENERIC_EAT, 1.0F, 1.0F);
        hearts(level, mob, GIFT_HEARTS);
    }

    // ---------------- state ----------------

    private static long now(MinecraftServer server) {
        return server.overworld().getGameTime();
    }

    /** Whether {@code mob} is leaving {@code player} alone for a gift. */
    static boolean isDistracted(Entity mob, Entity player, long now) {
        CompoundTag data = mob.getPersistentData();
        return data.contains(TAG) && data.getCompound(TAG).getLong(player.getStringUUID()) > now;
    }

    private static boolean isDistracted(Entity mob, Player player) {
        MinecraftServer server = mob.getServer();
        return server != null && isDistracted(mob, player, now(server));
    }

    /** Whether {@code mob} has picked {@code player} as its target or is angry at them. */
    private static boolean isAfter(Mob mob, ServerPlayer player) {
        if (mob.getTarget() == player || PersuadeGifts.neverTargets(mob.getType())) return true;
        Brain<?> brain = mob.getBrain();
        if (remembers(brain, MemoryModuleType.ATTACK_TARGET, player)) return true;
        if (remembers(brain, MemoryModuleType.ANGRY_AT, player.getUUID())) return true;
        if (mob instanceof Warden warden && warden.getEntityAngryAt().filter(e -> e == player).isPresent()) return true;
        return mob instanceof NeutralMob neutral && neutral.isAngryAt(player);
    }

    private static <T> boolean remembers(Brain<?> brain, MemoryModuleType<? extends T> type, T value) {
        if (!brain.hasMemoryValue(type)) return false;
        Optional<? extends T> memory = brain.getMemory(type);
        return memory.isPresent() && memory.get().equals(value);
    }

    /** Makes the mob let go of {@code player}, however it holds its targets; other targets stay. */
    private static void calm(Mob mob, ServerPlayer player) {
        Brain<?> brain = mob.getBrain();
        if (mob instanceof Warden warden) warden.clearAnger(player);
        if (mob instanceof NeutralMob neutral && player.getUUID().equals(neutral.getPersistentAngerTarget())) {
            neutral.stopBeingAngry();
        }
        if (remembers(brain, MemoryModuleType.ANGRY_AT, player.getUUID())) brain.eraseMemory(MemoryModuleType.ANGRY_AT);
        if (remembers(brain, MemoryModuleType.ROAR_TARGET, player)) brain.eraseMemory(MemoryModuleType.ROAR_TARGET);
        boolean targeted = mob.getTarget() == player;
        if (remembers(brain, MemoryModuleType.ATTACK_TARGET, player)) brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
        if (mob.getLastHurtByMob() == player) mob.setLastHurtByMob(null);
        // a lit creeper's swell goal keeps its own copy of the target: put the fuse out by hand
        if (mob instanceof Creeper creeper && (targeted || mob.getTarget() == null)) creeper.setSwellDir(-1);
        if (!targeted) return;
        mob.setTarget(null);
        mob.setAggressive(false);
        mob.getNavigation().stop();
    }

    // ---------------- while distracted ----------------

    @SubscribeEvent
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        if (event.getNewAboutToBeSetTarget() instanceof ServerPlayer player && isDistracted(event.getEntity(), player)) {
            event.setCanceled(true);
        }
    }

    /** Slimes hurt by touch, and an arrow or a creeper's fuse may already be on its way. */
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.getSource().getEntity() instanceof Mob mob && isDistracted(mob, player)) event.setCanceled(true);
    }

    /** Hurting the mob ends it: the mob then answers the hit as usual. */
    @SubscribeEvent
    public static void onDamaged(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || !mob.getPersistentData().contains(TAG)) return;
        if (event.getSource().getEntity() instanceof ServerPlayer player) forget(mob, player.getStringUUID());
    }

    private static void forget(Mob mob, String playerId) {
        CompoundTag tag = mob.getPersistentData().getCompound(TAG).copy();
        tag.remove(playerId);
        if (tag.isEmpty()) {
            mob.getPersistentData().remove(TAG);
            ACTIVE.remove(mob.getUUID());
        } else {
            mob.getPersistentData().put(TAG, tag);
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE.isEmpty()) return;
        long now = now(event.getServer());
        for (Map.Entry<UUID, ServerLevel> e : Map.copyOf(ACTIVE).entrySet()) {
            if (e.getValue().getEntity(e.getKey()) instanceof Mob mob && mob.isAlive()) {
                tick(event.getServer(), e.getValue(), mob, now);
            } else {
                ACTIVE.remove(e.getKey()); // unloaded keeps its tag and rejoins on load; dead is done
            }
        }
    }

    private static void tick(MinecraftServer server, ServerLevel level, Mob mob, long now) {
        CompoundTag tag = mob.getPersistentData().getCompound(TAG);
        for (String id : tag.getAllKeys().toArray(String[]::new)) {
            if (tag.getLong(id) <= now) {
                forget(mob, id);
                continue;
            }
            ServerPlayer player = server.getPlayerList().getPlayer(UUID.fromString(id));
            if (player != null) calm(mob, player);
        }
        if (mob.getPersistentData().contains(TAG) && now % PARTICLES_EVERY == 0) hearts(level, mob, 1);
    }

    /** A distracted mob loaded back from disk, or through a portal, rejoins the tick pass. */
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

    private static void hearts(ServerLevel level, LivingEntity mob, int count) {
        level.sendParticles(ParticleTypes.HEART, mob.getX(), mob.getY() + mob.getBbHeight() + 0.3, mob.getZ(),
            count, mob.getBbWidth() * 0.4, 0.2, mob.getBbWidth() * 0.4, 0.0);
    }
}
