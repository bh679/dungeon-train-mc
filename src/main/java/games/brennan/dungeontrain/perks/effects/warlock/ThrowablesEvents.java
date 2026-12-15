package games.brennan.dungeontrain.perks.effects.warlock;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.DungeonTotemsMorphBridge;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowKind;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowOutcome;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.entity.projectile.ThrownEgg;
import net.minecraft.world.entity.projectile.windcharge.WindCharge;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Throwables ({@link WarlockPerks#THROWABLES}). A thrower with the perk makes snowballs, eggs and
 * wind charges hurt what they hit ({@link WarlockPerks#throwDamage}), and can throw slimeballs, magma
 * cream and fire charges. What each does is {@link WarlockPerks#throwOutcome}: a snowball freezes
 * (Slowness I and fully frozen, so vanilla's freeze damage ticks), a slimeball slows harder (Slowness II),
 * magma cream sets the target alight, a fire charge explodes where it lands, breaking blocks, and an egg
 * may turn a mob into a baby chicken ({@link ThrowableChicks}) or a player into a chicken
 * ({@link DungeonTotemsMorphBridge}) for a while. Eggs still hatch chicks and wind charges still push.
 *
 * <p>Slimeballs, magma cream and fire charges fly as a vanilla {@link Snowball} showing that item, so no
 * new entity exists. Used on a block a fire charge still does what vanilla does there (lights it); only
 * a throw into the air is new.</p>
 *
 * <p>Every thrown item also flies further with points ({@link #throwSpeedFactor}), and a pearl can swap its
 * thrower with a weakened mob ({@link PearlSwapEvents}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ThrowablesEvents {

    private static final float THROW_VELOCITY = 1.5f;
    private static final float THROW_INACCURACY = 1.0f;
    /** Vanilla's damage for a player's wind charge. */
    private static final float WIND_CHARGE_DAMAGE = 1.0f;

    private ThrowablesEvents() {}

    /**
     * What to multiply the speed of {@code projectile}, thrown by {@code thrower}, by: more with points for
     * a thrown item (snowball, egg, pearl, potion, experience bottle) or a wind charge, 1 for anything else.
     */
    public static float throwSpeedFactor(Projectile projectile, Entity thrower) {
        if (!(thrower instanceof ServerPlayer player)) return 1.0f;
        if (!(projectile instanceof ThrowableItemProjectile) && !(projectile instanceof WindCharge)) return 1.0f;
        return WarlockPerks.throwSpeedFactor(Perks.rank(player, WarlockPerks.THROWABLES));
    }

    /** Items the perk adds as throws, carried by a snowball. */
    private static boolean isNewThrow(ItemStack stack) {
        return stack.is(Items.SLIME_BALL) || stack.is(Items.MAGMA_CREAM) || stack.is(Items.FIRE_CHARGE);
    }

    /** A slimeball, magma cream or fire charge used in the air: thrown, as a snowball would be. */
    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        ItemStack stack = event.getItemStack();
        if (!isNewThrow(stack)) return;
        Player player = event.getEntity();
        if (Perks.rank(player, WarlockPerks.THROWABLES) <= 0) return;
        Level level = player.level();
        boolean fiery = stack.is(Items.FIRE_CHARGE) || stack.is(Items.MAGMA_CREAM);
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
            fiery ? SoundEvents.FIRECHARGE_USE : SoundEvents.SNOWBALL_THROW,
            SoundSource.NEUTRAL, 0.5f, 0.4f / (level.getRandom().nextFloat() * 0.4f + 0.8f));
        if (!level.isClientSide) {
            Snowball thrown = new Snowball(level, player);
            thrown.setItem(stack.copyWithCount(1));
            thrown.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0f, THROW_VELOCITY, THROW_INACCURACY);
            level.addFreshEntity(thrown);
        }
        stack.consume(1, player);
        player.swing(event.getHand());
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
    }

    @SubscribeEvent
    public static void onImpact(ProjectileImpactEvent event) {
        Projectile projectile = event.getProjectile();
        if (!(projectile.level() instanceof ServerLevel level) || projectile.isRemoved()) return;
        if (!(projectile.getOwner() instanceof ServerPlayer thrower)) return;
        ThrowKind kind = kindOf(projectile);
        if (kind == null) return;
        int rank = Perks.rank(thrower, WarlockPerks.THROWABLES);
        if (rank <= 0) return;
        HitResult result = event.getRayTraceResult();
        LivingEntity living = result instanceof EntityHitResult hit && hit.getEntity() instanceof LivingEntity l
            && l != thrower ? l : null;
        ThrowOutcome outcome = WarlockPerks.throwOutcome(kind, rank);

        if (kind == ThrowKind.FIRE_CHARGE) {
            if (result.getType() == HitResult.Type.MISS) return;
            Vec3 at = result.getLocation();
            level.explode(projectile, at.x, at.y, at.z, outcome.blastPower(), false, Level.ExplosionInteraction.TNT);
            // the blast's hit leaves hurt immunity that would swallow the throw's own damage: clear it
            if (living != null && living.isAlive()) {
                living.invulnerableTime = 0;
                hurt(living, thrower, projectile, outcome.damageHp());
            }
            projectile.discard();
            return;
        }
        if (living == null) return;

        float damage = outcome.damageHp();
        // this hit lands first and its hurt immunity would swallow the wind charge's own ½♥: carry it
        if (kind == ThrowKind.WIND_CHARGE) damage += WIND_CHARGE_DAMAGE;
        hurt(living, thrower, projectile, damage);
        if (!living.isAlive()) return;
        int ticks = outcome.ticks();
        switch (outcome.effect()) {
            case FREEZE -> {
                living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks, outcome.slowness() - 1), thrower);
                freeze(living, ticks);
            }
            case SLOW -> living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks, outcome.slowness() - 1), thrower);
            case IGNITE -> {
                if (!living.fireImmune()) living.igniteForTicks(Math.max(ticks, living.getRemainingFireTicks()));
            }
            case CHICKEN -> {
                if (living.getRandom().nextDouble() * 100.0 < WarlockPerks.eggChancePercent(rank, living.getHealth())) {
                    chicken(level, thrower, living, ticks);
                }
            }
            case EXPLODE, PUSH -> { }
        }
    }

    private static void hurt(LivingEntity living, ServerPlayer thrower, Projectile projectile, float damage) {
        if (damage > 0f) living.hurt(thrower.damageSources().thrown(projectile, thrower), damage);
    }

    /** A mob becomes a baby chicken; a player the thrower may hurt becomes a chicken form. */
    private static void chicken(ServerLevel level, ServerPlayer thrower, LivingEntity living, int ticks) {
        if (living instanceof ServerPlayer player) {
            if (thrower.canHarmPlayer(player)) DungeonTotemsMorphBridge.morphFor(player, EntityType.CHICKEN, ticks);
        } else if (living instanceof Mob mob) {
            ThrowableChicks.chickify(level, mob, ticks);
        }
    }

    /**
     * Fully frozen for {@code ticks}, as if frostbite had fully charged, so vanilla's freeze damage ticks
     * (every 2 s). Frozen ticks melt two a tick, so the time is twice over the freeze point.
     */
    static void freeze(LivingEntity living, int ticks) {
        if (!living.canFreeze()) return;
        living.setTicksFrozen(Math.max(living.getTicksFrozen(), frozenTicksFor(living.getTicksRequiredToFreeze(), ticks)));
    }

    /** The frozen ticks that hold an entity fully frozen for {@code ticks}. */
    static int frozenTicksFor(int ticksToFreeze, int ticks) {
        return ticksToFreeze + 2 * ticks;
    }

    private static ThrowKind kindOf(Projectile projectile) {
        if (projectile instanceof Snowball snowball) {
            ItemStack item = snowball.getItem();
            if (item.is(Items.SLIME_BALL)) return ThrowKind.SLIMEBALL;
            if (item.is(Items.MAGMA_CREAM)) return ThrowKind.MAGMA_CREAM;
            if (item.is(Items.FIRE_CHARGE)) return ThrowKind.FIRE_CHARGE;
            return ThrowKind.SNOWBALL;
        }
        if (projectile instanceof ThrownEgg) return ThrowKind.EGG;
        if (projectile instanceof WindCharge) return ThrowKind.WIND_CHARGE;
        return null;
    }
}
