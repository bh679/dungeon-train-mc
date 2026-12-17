package games.brennan.dungeontrain.perks.effects.warlock;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.compat.DungeonTotemsMorphBridge;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.effects.warlock.minion.Minions;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowEffect;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowKind;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks.ThrowOutcome;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffect;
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
 * cream, fire charges, clay balls, nether bricks and wither skeleton skulls. What each does is {@link WarlockPerks#throwOutcome}: a snowball freezes
 * (Slowness I and fully frozen, so vanilla's freeze damage ticks), a slimeball slows harder (Slowness II),
 * magma cream sets the target alight, a fire charge explodes where it lands, breaking blocks, and an egg
 * may turn a mob into a baby chicken ({@link ThrowableChicks}) or a player into a chicken
 * ({@link DungeonTotemsMorphBridge}) for a while. Clay gives Mining Fatigue, a nether brick blinds
 * ({@link BlindedMobs}), and a skull explodes as a fire charge does and withers everything the blast
 * reaches. Eggs still hatch chicks and wind charges still push.
 *
 * <p>The added throws fly as a vanilla {@link Snowball} showing that item, so no new entity exists. Used
 * on a block a fire charge still lights it and a skull is still placed; only a throw into the air is new.</p>
 *
 * <p>Every thrown item also flies further with points ({@link #throwSpeedFactor}), and a pearl can swap its
 * thrower with a weakened mob ({@link PearlSwapEvents}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ThrowablesEvents {

    private static final float THROW_VELOCITY = 1.5f;
    private static final float THROW_INACCURACY = 1.0f;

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
        return carriedKind(stack) != null;
    }

    /** The throw an item the perk adds makes, or null for any other item. */
    private static ThrowKind carriedKind(ItemStack stack) {
        if (stack.is(Items.SLIME_BALL)) return ThrowKind.SLIMEBALL;
        if (stack.is(Items.MAGMA_CREAM)) return ThrowKind.MAGMA_CREAM;
        if (stack.is(Items.FIRE_CHARGE)) return ThrowKind.FIRE_CHARGE;
        if (stack.is(Items.CLAY_BALL)) return ThrowKind.CLAY_BALL;
        if (stack.is(Items.NETHER_BRICK)) return ThrowKind.NETHER_BRICK;
        if (stack.is(Items.WITHER_SKELETON_SKULL)) return ThrowKind.WITHER_SKULL;
        return null;
    }

    private static SoundEvent throwSound(ThrowKind kind) {
        return switch (kind) {
            case FIRE_CHARGE, MAGMA_CREAM -> SoundEvents.FIRECHARGE_USE;
            case WITHER_SKULL -> SoundEvents.WITHER_SHOOT;
            default -> SoundEvents.SNOWBALL_THROW;
        };
    }

    /** One of the perk's added items used in the air: thrown, as a snowball would be. */
    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        ItemStack stack = event.getItemStack();
        if (!isNewThrow(stack)) return;
        Player player = event.getEntity();
        if (Perks.rank(player, WarlockPerks.THROWABLES) <= 0) return;
        Level level = player.level();
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
            throwSound(carriedKind(stack)),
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

        if (outcome.blastPower() > 0f) {
            if (result.getType() == HitResult.Type.MISS) return;
            Vec3 at = result.getLocation();
            BlastReach reach = new BlastReach(projectile);
            level.explode(projectile, null, reach, at.x, at.y, at.z, outcome.blastPower(), false, Level.ExplosionInteraction.TNT);
            // the blast's hit leaves hurt immunity that would swallow the throw's own damage: clear it
            if (living != null && living.isAlive()) {
                living.invulnerableTime = 0;
                hurt(living, thrower, projectile, outcome.damageHp());
            }
            if (outcome.effect() == ThrowEffect.WITHER_BLAST) {
                for (LivingEntity reached : reach.reached()) afflict(reached, thrower, MobEffects.WITHER, outcome);
            }
            projectile.discard();
            return;
        }
        if (living == null) return;

        float damage = outcome.damageHp();
        // this hit lands first and its hurt immunity would swallow the wind charge's own ½♥: carry it
        if (kind == ThrowKind.WIND_CHARGE) damage += WarlockPerks.WIND_CHARGE_DAMAGE;
        hurt(living, thrower, projectile, damage);
        if (!living.isAlive()) return;
        int ticks = outcome.ticks();
        switch (outcome.effect()) {
            case FREEZE -> {
                living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks, outcome.level() - 1), thrower);
                freeze(living, ticks);
            }
            case SLOW -> living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks, outcome.level() - 1), thrower);
            case IGNITE -> {
                if (!living.fireImmune()) living.igniteForTicks(Math.max(ticks, living.getRemainingFireTicks()));
            }
            case CHICKEN -> {
                if (living.getRandom().nextDouble() * 100.0 < WarlockPerks.eggChancePercent(rank, living.getHealth())) {
                    chicken(level, thrower, living, ticks);
                }
            }
            case FATIGUE -> afflict(living, thrower, MobEffects.DIG_SLOWDOWN, outcome);
            case BLIND -> {
                if (living instanceof Mob mob) BlindedMobs.blind(level, mob, thrower, ticks);
                else afflict(living, thrower, MobEffects.BLINDNESS, outcome);
            }
            case EXPLODE, WITHER_BLAST, PUSH -> { }
        }
    }

    /** Gives the throw's potion effect to anything alive the thrower may harm, themself included. */
    private static void afflict(LivingEntity living, ServerPlayer thrower, Holder<MobEffect> effect, ThrowOutcome outcome) {
        if (!living.isAlive() || Minions.isMinion(living) && Minions.sameSide(thrower, living)) return;
        if (living instanceof Player player) {
            if (player.isCreative() || player.isSpectator()) return;
            if (player != thrower && !thrower.canHarmPlayer(player)) return;
        }
        living.addEffect(new MobEffectInstance(effect, outcome.ticks(), outcome.level() - 1), thrower);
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

    /** Which throw {@code projectile} is, or null for anything else. */
    static ThrowKind kindOf(Projectile projectile) {
        if (projectile instanceof Snowball snowball) {
            ThrowKind carried = carriedKind(snowball.getItem());
            return carried != null ? carried : ThrowKind.SNOWBALL;
        }
        if (projectile instanceof ThrownEgg) return ThrowKind.EGG;
        if (projectile instanceof WindCharge) return ThrowKind.WIND_CHARGE;
        return null;
    }
}
