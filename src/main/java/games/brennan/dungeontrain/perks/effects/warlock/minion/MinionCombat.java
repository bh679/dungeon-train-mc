package games.brennan.dungeontrain.perks.effects.warlock.minion;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.effects.warlock.ConvertFollowMath;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.AbstractGolem;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Who a minion fights, whom it can't hurt, and how it dies. It goes for what its owner hits or is hit by.
 * Nothing on the owner's side can hurt anything else on it once a minion is involved. Its death is
 * cancelled and it simply vanishes, which is what keeps it from dropping or crediting anything.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MinionCombat {

    static final String KEY_FALLEN = "gui.dungeontrain.warlock.minion.fallen";
    /** How long a blow given or taken counts as being in combat. */
    private static final int COMBAT_TICKS = 100;
    private static final byte DEATH_SOUND_EVENT = 3;

    private MinionCombat() {}

    // ---- choosing a target ----

    static void pickFight(ServerPlayer owner, Mob minion) {
        LivingEntity current = minion.getTarget();
        LivingEntity next = firstFair(owner, minion,
            recent(owner, owner.getLastHurtMob(), owner.getLastHurtMobTimestamp()),
            recent(owner, owner.getLastHurtByMob(), owner.getLastHurtByMobTimestamp()),
            recent(minion, minion.getLastHurtByMob(), minion.getLastHurtByMobTimestamp()),
            current);
        if (next != current) MinionBrain.fight(minion, next);
    }

    @Nullable
    private static LivingEntity recent(LivingEntity fighter, @Nullable LivingEntity other, int at) {
        return other != null && fighter.tickCount - at <= COMBAT_TICKS ? other : null;
    }

    @Nullable
    private static LivingEntity firstFair(ServerPlayer owner, Mob minion, LivingEntity... foes) {
        for (LivingEntity foe : foes) {
            if (foe != null && fairGame(owner, minion, foe)) return foe;
        }
        return null;
    }

    private static boolean fairGame(ServerPlayer owner, Mob minion, LivingEntity foe) {
        if (!foe.isAlive() || foe.level() != minion.level() || !ConvertFollowMath.mayFightAt(foe.distanceToSqr(owner))) return false;
        if (Minions.sameSide(owner, foe)) return false;
        if (foe instanceof Player player) return !player.isCreative() && !player.isSpectator() && owner.canHarmPlayer(player);
        return foe instanceof Mob;
    }

    @SubscribeEvent
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        LivingEntity mob = event.getEntity();
        LivingEntity next = event.getNewAboutToBeSetTarget();
        if (next == null || mob.level().isClientSide()) return;
        if (Minions.isMinion(mob)) {
            if (Minions.sameSide(mob, next)) event.setCanceled(true);
            return;
        }
        // golems and PlayerMobs go for any monster on sight; a minion that isn't after them is no monster
        if (Minions.isMinion(next) && (mob instanceof AbstractGolem || mob instanceof PlayerMobEntity)
            && next instanceof Mob minion && minion.getTarget() != mob) {
            event.setCanceled(true);
        }
    }

    // ---- friendly fire ----

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(AttackEntityEvent event) {
        if (event.getEntity().level().isClientSide()) return;
        if (Minions.isMinion(event.getTarget()) && Minions.sameSide(event.getEntity(), event.getTarget())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide()) return;
        Entity attacker = event.getSource().getEntity();
        if (attacker == null) attacker = event.getSource().getDirectEntity();
        if (attacker == null || attacker == victim) return;
        boolean byMinion = Minions.isMinion(attacker);
        if (!byMinion && !Minions.isMinion(victim)) return;
        if (Minions.sameSide(attacker, victim) || byMinion && isBystander(attacker, victim)) event.setCanceled(true);
    }

    /** An arrow or a throw flies on through its thrower's own side, so it can't slow, burn or change a minion either. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onProjectile(ProjectileImpactEvent event) {
        Entity thrower = event.getProjectile().getOwner();
        if (thrower == null || !(event.getRayTraceResult() instanceof EntityHitResult hit)) return;
        Entity struck = hit.getEntity();
        if (thrower == struck || !Minions.isMinion(thrower) && !Minions.isMinion(struck)) return;
        if (Minions.sameSide(thrower, struck)) event.setCanceled(true);
    }

    /** A player the minion isn't fighting: a stray arrow passes them by. */
    private static boolean isBystander(Entity minion, Entity victim) {
        return victim instanceof Player && minion instanceof Mob mob && mob.getTarget() != victim;
    }

    /** As with a tamed wolf, what a minion wears down counts as its owner's kill. */
    @SubscribeEvent
    public static void onDamaged(LivingDamageEvent.Post event) {
        if (event.getEntity().level().isClientSide() || event.getEntity() instanceof Player) return;
        Entity attacker = event.getSource().getEntity();
        if (attacker == null || !Minions.isMinion(attacker)) return;
        ServerPlayer owner = Minions.onlineOwner(attacker);
        if (owner != null) event.getEntity().setLastHurtByPlayer(owner);
    }

    /** A creeper minion's blast breaks nothing, spares its side and bystanders, and uses the creeper up. */
    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        Entity source = event.getExplosion().getDirectSourceEntity();
        if (event.getLevel().isClientSide() || !(source instanceof Mob) || !Minions.isMinion(source)) return;
        event.getAffectedBlocks().clear();
        event.getAffectedEntities().removeIf(e -> !(e instanceof LivingEntity) || Minions.sameSide(source, e) || isBystander(source, e));
        ServerPlayer owner = Minions.onlineOwner(source);
        if (owner != null) MinionKeeper.strike(owner, source.getUUID());
    }

    // ---- dying, changing, being handed things ----

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Mob minion) || !Minions.isMinion(minion)) return;
        if (!(minion.level() instanceof ServerLevel level)) return;
        event.setCanceled(true);
        ServerPlayer owner = Minions.onlineOwner(minion);
        if (owner != null) {
            MinionKeeper.strike(owner, minion.getUUID());
            owner.displayClientMessage(Component.translatable(KEY_FALLEN, minion.getDisplayName()), true);
        }
        level.broadcastEntityEvent(minion, DEATH_SOUND_EVENT);
        MinionKeeper.vanish(minion);
    }

    /** A drowned, stray or zombified minion would be a new mob, and nobody's. */
    @SubscribeEvent
    public static void onConvert(LivingConversionEvent.Pre event) {
        if (Minions.isMinion(event.getEntity())) event.setCanceled(true);
    }

    /** Minions take no gifts or barter; only a name tag works on them. */
    @SubscribeEvent
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide() || !Minions.isMinion(event.getTarget())) return;
        if (!event.getItemStack().is(Items.NAME_TAG)) event.setCanceled(true);
    }
}
