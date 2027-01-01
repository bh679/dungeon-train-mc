package games.brennan.dungeontrain.wind;

import games.brennan.dungeonperks.perks.effects.speedster.SpeedsterPerks;
import games.brennan.dungeontrain.util.ProjectilePush;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;

/**
 * Applies one tick of wind to an entity: {@code deltaMovement += heading × strength × multiplier}, scaled down
 * by knockback resistance for living things. Horizontal only — the wind shoves, it doesn't lift.
 *
 * <p>Additive on {@code deltaMovement}, which Sable leaves to the entity: a rider is carried positionally plus
 * an inherited velocity that never appears in {@code deltaMovement} (see {@code SableEntityCarry}), so the wind
 * stacks on top of the carriage's motion instead of fighting it.</p>
 */
public final class WindPush {

    /**
     * Downwind speed (blocks/tick) past which the wind stops adding. Without a cap an entity that isn't moving
     * (a frozen or non-ticking one) would bank velocity every tick and be launched when it next moves.
     */
    static final double MAX_DOWNWIND_SPEED = 0.6;
    /**
     * Downwind speed band below {@link #MAX_DOWNWIND_SPEED} over which the push eases to nothing, instead of
     * switching off at the cap (a hard cut made an arrow's drift stutter as its speed crossed it).
     */
    static final double TAPER = 0.25;
    /**
     * {@link #MAX_DOWNWIND_SPEED} for a glider: above normal elytra glide speed, so a tailwind still carries you
     * along, but below rocket speed, so it never adds to a boost.
     */
    static final double MAX_GLIDE_DOWNWIND_SPEED = 1.6;
    /**
     * Speed along X or Z (blocks/tick) under which Minecraft treats a living thing as standing still: it zeroes
     * each axis below this every tick, so a smaller push never moves it.
     */
    static final double STILL_SPEED = 0.003;

    /** The movement speed modifier vanilla's Slowness effect adds: -15% per level. */
    static final ResourceLocation SLOWNESS_MODIFIER = ResourceLocation.withDefaultNamespace("effect.slowness");

    private WindPush() {}

    /** The profile multiplier for {@code e}'s category. */
    public static double multiplier(WindProfile.Multipliers m, Entity e) {
        if (e instanceof Player) return m.player();
        if (e instanceof ItemEntity) return m.item();
        if (e instanceof ExperienceOrb) return m.xp();
        if (e instanceof Projectile) return m.projectile();
        if (e instanceof LivingEntity) return m.mob();
        return m.other();
    }

    /** An entity's stand-in for mass: its bounding-box volume. */
    public static double mass(Entity e) {
        double w = e.getBbWidth();
        return w * w * e.getBbHeight();
    }

    /**
     * The push {@code e} would get from {@code w} this tick (blocks/tick², 0 for none):
     * <ol>
     *   <li>the wind ({@code extra} on top, e.g. the sneak factor; {@code airFactor} for a living thing off the
     *       ground),</li>
     *   <li>less the grip a grounded thing has for its weight ({@link WindProfile.Weight#threshold}) — the
     *       wind has to beat that before it moves anything,</li>
     *   <li>times the category multiplier, the light-things boost ({@link WindProfile.Weight#boost}),
     *       (1 − knockback resistance) and the {@linkplain #slownessFactor Slowness factor}.</li>
     * </ol>
     */
    public static double accel(Entity e, WindSample w, WindProfile profile, double extra) {
        return accel(e, w.strength(), profile, extra, e.onGround());
    }

    /** {@link #accel(Entity, WindSample, WindProfile, double)} as if {@code e} were standing, or in the air. */
    static double accel(Entity e, double strength, WindProfile profile, double extra, boolean grounded) {
        double wind = strength * extra;
        if (e instanceof LivingEntity && !grounded) wind *= profile.airFactor();
        if (gliding(e)) wind *= profile.elytraFactor();
        double mass = mass(e);
        if (grounded) wind -= profile.weight().threshold(mass);
        if (wind <= 0.0) return 0.0;
        double a = wind * multiplier(profile.multipliers(), e) * profile.weight().boost(mass);
        if (e instanceof LivingEntity rider) a *= SpeedsterPerks.windFactor(rider); // Wind Resistance perk, players and echoes
        if (e instanceof LivingEntity living) {
            a *= 1.0 - Math.min(1.0, Math.max(0.0, living.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE)));
            a *= slownessFactor(living);
        }
        return Math.max(0.0, a);
    }

    /**
     * The share of the wind left on {@code e} under Slowness: the same share it leaves of their walking speed, so
     * being slowed never lets the wind win against someone who could walk into it before. Other speed changes
     * (sprinting, perks, forms) don't count.
     */
    static double slownessFactor(LivingEntity e) {
        AttributeInstance speed = e.getAttribute(Attributes.MOVEMENT_SPEED);
        AttributeModifier slowness = speed == null ? null : speed.getModifier(SLOWNESS_MODIFIER);
        return slowness == null ? 1.0 : slownessFactor(slowness.amount());
    }

    /** {@link #slownessFactor(LivingEntity)} for a Slowness modifier of {@code amount} (-0.15 per level). */
    static double slownessFactor(double amount) {
        return Math.max(0.0, Math.min(1.0, 1.0 + amount));
    }

    /**
     * Whether {@code w} is strong enough to move {@code e} where it is now: a breeze its grip holds against on the
     * ground can still drift it in the air.
     */
    public static boolean moves(Entity e, WindSample w, WindProfile profile, double extra) {
        return beatsStandstill(accel(e, w, profile, extra), w);
    }

    /** Whether a push of {@code accel} along {@code w} gets past {@link #STILL_SPEED} on either axis. */
    static boolean beatsStandstill(double accel, WindSample w) {
        return Math.max(Math.abs(w.dirX()), Math.abs(w.dirZ())) * accel >= STILL_SPEED;
    }

    /**
     * Push {@code e} by {@code w}; returns the acceleration applied (0 when capped or calm).
     *
     * <p>Projectiles get the two extra steps in {@link ProjectilePush} so their drift reads smoothly: a stuck one
     * is left alone, and a pushed one has its new velocity sent to clients this tick.</p>
     */
    public static double apply(Entity e, WindSample w, WindProfile profile, double extra) {
        if (ProjectilePush.stuck(e)) return 0.0;
        double a = accel(e, w, profile, extra) * taper(e.getDeltaMovement(), w, gliding(e));
        if (a <= 0.0) return 0.0;
        Vec3 v = e.getDeltaMovement();
        e.setDeltaMovement(v.x + w.dirX() * a, v.y, v.z + w.dirZ() * a);
        ProjectilePush.markPushed(e);
        return a;
    }

    /** Whether {@code e} is gliding on an elytra. */
    public static boolean gliding(Entity e) {
        return e instanceof LivingEntity living && living.isFallFlying();
    }

    /**
     * 1 well under the downwind cap ({@link #MAX_GLIDE_DOWNWIND_SPEED} while gliding), easing to 0 across the last
     * {@link #TAPER} of it.
     */
    static double taper(Vec3 v, WindSample w, boolean gliding) {
        return taper(v.x * w.dirX() + v.z * w.dirZ(), gliding);
    }

    /** {@link #taper(Vec3, WindSample, boolean)} for a speed along the wind. */
    static double taper(double downwind, boolean gliding) {
        double cap = gliding ? MAX_GLIDE_DOWNWIND_SPEED : MAX_DOWNWIND_SPEED;
        return Math.max(0.0, Math.min(1.0, (cap - downwind) / TAPER));
    }
}
