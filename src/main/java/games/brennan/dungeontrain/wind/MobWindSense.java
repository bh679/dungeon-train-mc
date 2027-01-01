package games.brennan.dungeontrain.wind;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * From Diff-Level {@link #START_LEVEL}, hostile mobs and PlayerMobs out in the wind know what is coming:
 * <ul>
 *   <li><b>They crouch</b> before a gust that would take them over the edge: the wind has only
 *       {@link WindProfile#sneakFactor} of its hold on them and they walk at {@link #CROUCH_SPEED}, like a player.</li>
 *   <li><b>They jump into the wind</b>, just hard enough to come down on the train, and don't jump or leap at all
 *       while nothing would land them ({@link WindForecast}).</li>
 * </ul>
 * They see as far ahead as a player does: {@link WindProfile#visualLeadTicks}, when the streaks and the sound of a
 * gust start. Fed by {@link WindServer} for mobs near a player; anything further off behaves as before.
 *
 * <p>Nothing here is saved: pose and speed change are both gone when a mob is loaded again.</p>
 */
public final class MobWindSense {

    /** First Diff-Level at which mobs mind the wind. */
    static final int START_LEVEL = 200;
    /** Walking speed left while crouching against the wind: a sneaking player's. */
    static final double CROUCH_SPEED = 0.3;
    /** Ticks between two looks at the wind ahead. */
    private static final int LOOK_PERIOD = 4;
    /** Ticks a look stays good for; a mob not looked at for longer is out of the wind. */
    private static final int LOOK_LASTS = LOOK_PERIOD + 2;
    /** Ticks without danger before a mob stands up again. */
    private static final int STAND_UP_AFTER = 10;
    /** Longest jump forecast, ticks. */
    private static final int JUMP_TICKS = 40;

    private static final ResourceLocation CROUCH_MODIFIER =
            ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "wind_crouch");

    /** What one mob last saw. */
    private static final class Sense {
        long lookedAt = Long.MIN_VALUE / 2;
        long dangerAt = Long.MIN_VALUE / 2;
        List<Trains.Carriage> near = List.of();
        boolean exposed;
        boolean crouching;
        boolean ownsPose;
    }

    /** Server thread only. */
    private static final Map<Mob, Sense> SENSES = new WeakHashMap<>();

    private MobWindSense() {}

    /** Whether {@code e} is a mob that minds the wind. */
    private static boolean minds(ServerLevel level, Entity e) {
        return e instanceof Mob mob && (mob instanceof Enemy || mob instanceof PlayerMobEntity)
                && !mob.isNoAi() && mindsAt(levelOf(level, mob));
    }

    static boolean mindsAt(int diffLevel) {
        return diffLevel >= START_LEVEL;
    }

    /** A room's extra hostile keeps the level it came at; everyone else has the run's. */
    private static int levelOf(ServerLevel level, Mob mob) {
        var data = mob.getPersistentData();
        return data.contains(CarriageContentsPlacer.NBT_SPAWN_LEVEL)
                ? data.getInt(CarriageContentsPlacer.NBT_SPAWN_LEVEL) : DifficultyProgression.currentTier(level);
    }

    /** Whether {@code e} is crouching against the wind. */
    static boolean bracing(Entity e) {
        Sense sense = e instanceof Mob mob ? SENSES.get(mob) : null;
        return sense != null && sense.crouching;
    }

    // ---- crouching --------------------------------------------------------------------------------

    /** Every few ticks: see what wind is coming for {@code e} and crouch or stand up. */
    static void look(ServerLevel level, WindServer.State s, Entity e, List<Trains.Carriage> near, long tick) {
        if (!(e instanceof Mob mob)) return;
        Sense sense = SENSES.get(mob);
        if (sense != null && tick - sense.lookedAt < LOOK_PERIOD) {
            if (sense.crouching) holdPose(mob, sense);
            return;
        }
        if (!minds(level, e)) return;
        if (sense == null) {
            sense = new Sense();
            // Spread over the ticks, so a roof full of mobs doesn't look up all at once.
            sense.lookedAt = tick - Math.floorMod(mob.getId(), LOOK_PERIOD);
            SENSES.put(mob, sense);
            return;
        }
        sense.lookedAt = tick;
        sense.near = near;
        WindSample[] winds = ahead(level, s, mob, tick, s.profile().visualLeadTicks());
        WindSample worst = WindForecast.strongest(winds);
        sense.exposed = !worst.isCalm() && "EXPOSED".equals(WindServer.nearVerdict(near, mob, worst));
        if (sense.exposed && mob.onGround() && WindForecast.blownOff(winds,
                strength -> WindPush.accel(mob, strength, s.profile(), 1.0, true), deck(near, mob))) {
            sense.dangerAt = tick;
            if (!sense.crouching) crouch(mob, sense);
        }
        // Never in mid-air: the jump was judged crouching.
        boolean safe = mob.onGround() && tick - sense.dangerAt >= STAND_UP_AFTER;
        if (sense.crouching && (!sense.exposed || safe)) standUp(mob, sense);
        if (sense.crouching) holdPose(mob, sense);
    }

    /** Stand up every mob that left the wind without another look: gone indoors, off the train, or the wind stopped. */
    static void relax(long tick) {
        for (Map.Entry<Mob, Sense> entry : SENSES.entrySet()) {
            Sense sense = entry.getValue();
            if (!sense.crouching || tick - sense.lookedAt <= LOOK_LASTS) continue;
            standUp(entry.getKey(), sense);
        }
        SENSES.entrySet().removeIf(entry -> entry.getKey().isRemoved());
    }

    static void clear() {
        SENSES.clear();
    }

    private static void crouch(Mob mob, Sense sense) {
        sense.crouching = true;
        sense.ownsPose = false;
        holdPose(mob, sense);
        AttributeInstance speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            speed.addOrUpdateTransientModifier(new AttributeModifier(CROUCH_MODIFIER, CROUCH_SPEED - 1.0,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    /** Crouch unless the mob is already crouching for its own reasons, or is doing something else with its body. */
    private static void holdPose(Mob mob, Sense sense) {
        if (mob.getPose() != Pose.STANDING) return;
        mob.setPose(Pose.CROUCHING);
        sense.ownsPose = true;
    }

    private static void standUp(Mob mob, Sense sense) {
        sense.crouching = false;
        if (sense.ownsPose && mob.getPose() == Pose.CROUCHING) mob.setPose(Pose.STANDING);
        AttributeInstance speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(CROUCH_MODIFIER);
    }

    // ---- jumping ----------------------------------------------------------------------------------

    /**
     * How hard {@code mob}, leaving the ground at {@code velocity}, must lean into the wind to stay on the train.
     * {@code own} is the part of that speed the mob makes itself, without the wind it is already sliding with: the speed to add, {@link Vec3#ZERO} for none, or {@code null} when it shouldn't jump now.
     */
    public static Vec3 leanFor(Mob mob, Vec3 velocity, Vec3 own) {
        if (!(mob.level() instanceof ServerLevel level)) return Vec3.ZERO;
        Sense sense = SENSES.get(mob);
        long tick = level.getGameTime();
        if (sense == null || !sense.exposed || tick - sense.lookedAt > LOOK_LASTS) return Vec3.ZERO;
        WindServer.State s = WindServer.state();
        WindSample[] winds = ahead(level, s, mob, tick, JUMP_TICKS);
        WindSample worst = WindForecast.strongest(winds);
        if (worst.isCalm()) return Vec3.ZERO;
        double extra = sense.crouching ? s.profile().sneakFactor() : 1.0;
        double lean = WindForecast.lean(
                new WindForecast.Leap(velocity.x, velocity.y, velocity.z, mob.getGravity()),
                new WindForecast.Leap(own.x, velocity.y, own.z, mob.getGravity()), winds,
                strength -> WindPush.accel(mob, strength, s.profile(), extra, false),
                strength -> WindPush.accel(mob, strength, s.profile(), extra, true), deck(sense.near, mob));
        if (lean == WindForecast.NO_LEAN) return null;
        if (lean == 0) return Vec3.ZERO;
        return new Vec3(-worst.dirX() * lean, 0.0, -worst.dirZ() * lean);
    }

    /** {@link #leanFor} for a plain jump from where {@code mob} walks or stands. */
    public static Vec3 leanForJump(Mob mob) {
        Vec3 now = mob.getDeltaMovement();
        return leanFor(mob, new Vec3(now.x, jumpSpeed(mob), now.z), walking(mob));
    }

    /** The speed {@code mob}'s own legs give it at full stride: a mob steers by yaw and {@code zza}. */
    private static Vec3 walking(Mob mob) {
        double stride = mob.getSpeed() * mob.zza / (1.0 - WindForecast.GROUND_DRAG);
        double yaw = Math.toRadians(mob.getYRot());
        return new Vec3(-Math.sin(yaw) * stride, 0.0, Math.cos(yaw) * stride);
    }

    /** The upward speed of {@code mob}'s jump, as {@code LivingEntity#getJumpPower} works it out on plain blocks. */
    private static double jumpSpeed(Mob mob) {
        return mob.getAttributeValue(Attributes.JUMP_STRENGTH) + mob.getJumpBoostPower();
    }

    // ---- shared -----------------------------------------------------------------------------------

    private static WindSample[] ahead(ServerLevel level, WindServer.State s, Mob mob, long tick, int ticks) {
        return s.ahead(mob.getX(), tick, ticks, WindZones.positionFactor(level, mob.blockPosition()));
    }

    /** The carriage groups around {@code mob} as one deck. */
    private static WindForecast.Deck deck(List<Trains.Carriage> near, Mob mob) {
        List<WindForecast.Deck> decks = new ArrayList<>(near.size());
        for (Trains.Carriage c : near) {
            if (!(c.ship() instanceof SableManagedShip sable)) continue;
            WindForecast.Deck deck = TrainExposure.deckAround(sable.subLevel(), mob);
            if (deck != null) decks.add(deck);
        }
        return new WindForecast.Deck() {
            @Override
            public boolean under(double dx, double dz) {
                for (WindForecast.Deck d : decks) if (d.under(dx, dz)) return true;
                return false;
            }

            @Override
            public boolean holds(double dx, double dz) {
                for (WindForecast.Deck d : decks) if (d.holds(dx, dz)) return true;
                return false;
            }

            @Override
            public boolean solid(double dx, double dy, double dz) {
                for (WindForecast.Deck d : decks) if (d.solid(dx, dy, dz)) return true;
                return false;
            }
        };
    }
}
