package games.brennan.dungeontrain.perks.effects.warlock;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.PerkAttributeModifiers;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.effects.warlock.minion.Minions;
import games.brennan.dungeontrain.ship.sable.SableEntityCarry;
import games.brennan.dungeontrain.train.CarriagePets;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.WaterBoundPathNavigation;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.ElderGuardian;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raider;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Convert Mob ({@link WarlockPerks#CONVERT_MOB}): sneak and right-click a hostile mob with an empty
 * hand. For {@link WarlockPerks#convertTicks} it fights hostile mobs within
 * {@link WarlockPerks#CONVERT_FIGHT_RANGE} and never targets a player, wearing purple sparks, then
 * turns back. One converted mob per player at a time; a new one releases the last. Then the perk rests
 * for {@link WarlockPerks#convertCooldownTicks}.
 *
 * <p>While converted it has {@link WarlockPerks#convertHealthBonus} more max health, its health raised
 * in step; turning back takes the bonus away again.</p>
 *
 * <p>It keeps to its player like a pet: with nothing to fight it walks after them
 * ({@link ConvertFollowGoal}), and out of range it teleports to them, dropping a fight it was drawn too
 * far into ({@link ConvertFollowMath}). As with a pet, not while it rides something or is leashed, nor
 * to a player who is dead, spectating or in another dimension.</p>
 *
 * <p>Bosses, mobs with a boss bar ({@link BossBarMobs}), raid captains, PlayerMobs (Echoes included) and
 * tamed mobs can't be converted. The mob
 * carries its conversion in its persistent data ({@link #TAG}: owner, end time), so it survives a save;
 * live conversions are also kept in {@link #ACTIVE} for the once-a-second retarget pass.</p>
 *
 * <p>The cooldown and the last converted mob are top-level keys of the player's persistent data, so
 * they reset each life, as {@code RestockVillager}'s do.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ConvertMobEvents {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String TAG = "dungeontrain:converted";
    static final String COOLDOWN_KEY = "dungeontrain:convert_mob_ready_at";
    static final String LAST_KEY = "dungeontrain:convert_mob_last";
    static final String KEY_COOLDOWN = "gui.dungeontrain.warlock.ready_in";
    static final String KEY_IMMUNE = "gui.dungeontrain.warlock.convert.immune";
    static final String KEY_DONE = "gui.dungeontrain.warlock.convert.done";
    private static final int RETARGET_EVERY = 20;
    private static final int TELEPORT_CHECK_EVERY = 10;

    /**
     * Converted mobs in memory, for the tick passes. The mob itself, not its level: a level can't look
     * up a mob whose chunk has stopped ticking, which is just the one left behind by the train.
     */
    private static final Map<UUID, Mob> ACTIVE = new ConcurrentHashMap<>();

    private ConvertMobEvents() {}

    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            if (isAttempt(event.getEntity(), event.getTarget(), event.getHand())) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
            }
            return;
        }
        if (!isAttempt(player, event.getTarget(), event.getHand())) return;
        Mob mob = (Mob) event.getTarget();
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!convertible(mob)) {
            player.displayClientMessage(Component.translatable(KEY_IMMUNE, mob.getDisplayName()), true);
            return;
        }
        int rank = Perks.rank(player, WarlockPerks.CONVERT_MOB);
        long now = player.server.overworld().getGameTime();
        long left = cooldownLeft(player, rank, now);
        if (left > 0) {
            player.displayClientMessage(Component.translatable(KEY_COOLDOWN, Component.translatable("gui.dungeontrain.perks.stat.unit.seconds", (left + 19) / 20)), true);
            return;
        }
        convert(player, mob, rank, now);
    }

    /** Sneaking, empty main hand, at a hostile mob, with the perk. */
    private static boolean isAttempt(Player player, Entity target, InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND && player.isShiftKeyDown() && player.getMainHandItem().isEmpty()
            && target instanceof Mob && target instanceof Enemy && target.isAlive()
            && Perks.rank(player, WarlockPerks.CONVERT_MOB) > 0;
    }

    /** Not a boss, a boss-bar mob, a raid captain, a PlayerMob or someone's pet or minion. */
    static boolean convertible(Mob mob) {
        if (mob.getType().is(Tags.EntityTypes.BOSSES)) return false;
        if (BossBarMobs.hasBossBar(mob)) return false;
        if (mob instanceof WitherBoss || mob instanceof EnderDragon || mob instanceof Warden || mob instanceof ElderGuardian) {
            return false;
        }
        if (mob instanceof Raider raider && raider.isCaptain()) return false;
        if (mob instanceof PlayerMobEntity || Minions.isMinion(mob)) return false;
        return !(mob instanceof OwnableEntity owned && owned.getOwnerUUID() != null);
    }

    /** {@link #cooldownLeft(ServerPlayer, int, long)} at the player's own rank and the current time. */
    public static long cooldownLeft(ServerPlayer player) {
        return cooldownLeft(player, Perks.rank(player, WarlockPerks.CONVERT_MOB), player.server.overworld().getGameTime());
    }

    /** Ticks left before the player may convert again; a time from another world's clock counts as run out. */
    static long cooldownLeft(ServerPlayer player, int rank, long now) {
        long readyAt = player.getPersistentData().getLong(COOLDOWN_KEY);
        long left = readyAt - now;
        // further off than a full cooldown can only be another world's clock (a nap): it has run out
        return left <= 0 || left > WarlockPerks.convertCooldownTicks(Math.max(1, rank)) ? 0 : left;
    }

    private static void convert(ServerPlayer player, Mob mob, int rank, long now) {
        CompoundTag data = player.getPersistentData();
        if (data.hasUUID(LAST_KEY)) release(data.getUUID(LAST_KEY));
        CompoundTag tag = new CompoundTag();
        tag.putUUID("owner", player.getUUID());
        tag.putLong("until", now + WarlockPerks.convertTicks(rank));
        mob.getPersistentData().put(TAG, tag);
        ACTIVE.put(mob.getUUID(), mob);
        data.putUUID(LAST_KEY, mob.getUUID());
        data.putLong(COOLDOWN_KEY, now + WarlockPerks.convertCooldownTicks(rank));
        setHealthBonus(mob, WarlockPerks.convertHealthBonus(rank));
        games.brennan.dungeontrain.perks.cooldown.PerkCooldownEffects.sync(player);
        mob.setTarget(null);
        mob.setLastHurtByMob(null);
        addFollowGoal(mob);
        sparks(mob, 20);
        player.displayClientMessage(Component.translatable(KEY_DONE, mob.getDisplayName()), true);
        LOGGER.debug("[DT-Perks] convert-mob rank {} by {}: {} for {} t", rank, player.getScoreboardName(),
            mob.getName().getString(), WarlockPerks.convertTicks(rank));
    }

    /** Turns a converted mob back now, wherever it is loaded. */
    private static void release(UUID id) {
        Mob mob = ACTIVE.remove(id);
        if (mob != null && !mob.isRemoved()) turnBack(mob);
    }

    private static void turnBack(Mob mob) {
        setHealthBonus(mob, 0.0);
        mob.getPersistentData().remove(TAG);
        ACTIVE.remove(mob.getUUID());
        removeFollowGoal(mob);
        mob.setTarget(null);
    }

    /**
     * Sets the converted mob's max-health bonus (a share of its base; 0 removes it), keeping the share
     * of health it has: a half-health zombie stays at half. Saved with the mob, so it holds over a reload.
     */
    private static void setHealthBonus(Mob mob, double share) {
        float before = mob.getMaxHealth();
        float fraction = before > 0f ? mob.getHealth() / before : 1f;
        PerkAttributeModifiers.apply(mob, Attributes.MAX_HEALTH, WarlockPerks.CONVERT_MOB, share,
            AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        float after = mob.getMaxHealth();
        if (after != before) mob.setHealth(Math.min(after, Math.max(Float.MIN_VALUE, fraction * after)));
    }

    /** The player {@code entity} is converted to right now, or null. */
    public static UUID ownerOf(Entity entity) {
        if (entity.getServer() == null || !isConverted(entity, entity.getServer().overworld().getGameTime())) return null;
        CompoundTag tag = entity.getPersistentData().getCompound(TAG);
        return tag.hasUUID("owner") ? tag.getUUID("owner") : null;
    }

    /** Goals aren't saved, so this also runs when a converted mob loads. */
    private static void addFollowGoal(Mob mob) {
        removeFollowGoal(mob);
        mob.goalSelector.addGoal(ConvertFollowGoal.PRIORITY, new ConvertFollowGoal(mob));
    }

    private static void removeFollowGoal(Mob mob) {
        mob.goalSelector.removeAllGoals(goal -> goal instanceof ConvertFollowGoal);
    }

    /** The player a converted mob should keep to now, or null when it can't or shouldn't follow. */
    @Nullable
    static ServerPlayer followed(Mob mob) {
        CompoundTag tag = mob.getPersistentData().getCompound(TAG);
        if (mob instanceof Shulker) return null; // fixed to its block
        if (!tag.hasUUID("owner") || mob.isPassenger() || mob.isLeashed()) return null;
        ServerPlayer player = mob.getServer().getPlayerList().getPlayer(tag.getUUID("owner"));
        if (player == null || !player.isAlive() || player.isSpectator() || player.level() != mob.level()) return null;
        return player;
    }

    /** Brings a converted mob that is out of range, or fell off its player's train, to its player. */
    private static void teleportIfFar(Mob mob) {
        ServerPlayer player = followed(mob);
        if (player == null) return;
        boolean fighting = isFighting(mob);
        if (ConvertFollowMath.teleports(mob.distanceToSqr(player), fighting)
                || ConvertFollowMath.fellOffTrain(mob.getY(), player.getY(), SableEntityCarry.carrier(player) != null,
                    SableEntityCarry.carrier(mob) != null, fighting)) {
            bring(mob, player);
        }
    }

    /**
     * Brings a converted mob to its player from wherever it is, as a pet stuck under a carriage floor is.
     *
     * @return false when it isn't converted, or can't be brought now
     */
    public static boolean bringBack(Entity entity) {
        if (!(entity instanceof Mob mob) || !isConverted(mob)) return false;
        ServerPlayer player = followed(mob);
        return player != null && bring(mob, player);
    }

    private static boolean bring(Mob mob, ServerPlayer player) {
        // a guardian on dry land only flops
        if (mob.getNavigation() instanceof WaterBoundPathNavigation && !player.isInWater()) return false;
        if (!CarriagePets.bringTo(mob, player)) return false;
        mob.setTarget(null);
        mob.setLastHurtByMob(null);
        return true;
    }

    private static boolean isFighting(Mob mob) {
        LivingEntity target = mob.getTarget();
        return target != null && target.isAlive();
    }

    /** True while {@code entity} fights for someone. */
    public static boolean isConverted(Entity entity) {
        return entity.getServer() != null && isConverted(entity, entity.getServer().overworld().getGameTime());
    }

    static boolean isConverted(Entity entity, long now) {
        CompoundTag tag = entity.getPersistentData().getCompound(TAG);
        return !tag.isEmpty() && tag.getLong("until") > now;
    }

    @SubscribeEvent
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        LivingEntity mob = event.getEntity();
        if (mob.level().isClientSide) return;
        if (!isConverted(mob, mob.getServer().overworld().getGameTime())) return;
        LivingEntity next = event.getNewAboutToBeSetTarget();
        if (next instanceof Player || next != null && isConverted(next, mob.getServer().overworld().getGameTime())) {
            event.setCanceled(true);
        }
    }

    /** A converted mob loaded back from disk rejoins the retarget pass. */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof Mob mob)) return;
        if (mob.getPersistentData().contains(TAG)) {
            ACTIVE.put(mob.getUUID(), mob);
            addFollowGoal(mob);
        }
    }

    /** Holds mobs, and so their levels: let a closed world (singleplayer) go. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ACTIVE.clear();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE.isEmpty()) return;
        long now = event.getServer().overworld().getGameTime();
        if (now % TELEPORT_CHECK_EVERY != 0) return;
        boolean retargets = now % RETARGET_EVERY == 0;
        for (Mob mob : List.copyOf(ACTIVE.values())) {
            if (!mob.isAlive()) {
                // unloaded keeps its tag and rejoins on load; dead is done
                ACTIVE.remove(mob.getUUID(), mob);
                continue;
            }
            if (!isConverted(mob, now)) {
                turnBack(mob);
                continue;
            }
            teleportIfFar(mob);
            if (!retargets) continue;
            retarget(mob, now);
            sparks(mob, 3);
        }
    }

    /**
     * Keeps a converted mob on the nearest hostile in range, never on a player or a fellow convert, nor
     * on anything so far from its player that going after it would only bring it teleporting back.
     */
    private static void retarget(Mob mob, long now) {
        LivingEntity current = mob.getTarget();
        if (current != null && current.isAlive() && !(current instanceof Player) && !isConverted(current, now)) return;
        double range = WarlockPerks.CONVERT_FIGHT_RANGE;
        ServerPlayer player = followed(mob);
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (LivingEntity other : mob.level().getEntitiesOfClass(LivingEntity.class, mob.getBoundingBox().inflate(range),
                o -> o != mob && o.isAlive() && o instanceof Enemy && !isConverted(o, now) && !Minions.isMinion(o)
                    && (player == null || ConvertFollowMath.mayFightAt(o.distanceToSqr(player))))) {
            double d = mob.distanceToSqr(other);
            if (d < bestDist && d <= range * range) {
                bestDist = d;
                best = other;
            }
        }
        mob.setTarget(best);
    }

    private static void sparks(Mob mob, int count) {
        if (mob.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.WITCH, mob.getX(), mob.getY() + mob.getBbHeight() * 0.8, mob.getZ(),
                count, mob.getBbWidth() * 0.4, mob.getBbHeight() * 0.3, mob.getBbWidth() * 0.4, 0.0);
        }
    }
}
