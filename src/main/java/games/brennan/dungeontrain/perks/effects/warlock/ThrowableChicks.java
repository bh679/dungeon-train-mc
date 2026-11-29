package games.brennan.dungeontrain.perks.effects.warlock;

import games.brennan.dungeontrain.DungeonTrain;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Chicken;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * The Throwables egg's chick: a mob an egg changes is saved whole (its NBT, so its UUID, health and gear)
 * onto a baby chicken that takes its place, and comes back where the chick is once the time is up and
 * it fits there. Kill the chick and the mob is gone, with only the chick's drops.
 *
 * <p>The saved mob rides the chick's persistent data, so a save, a reload or an unloaded chunk still
 * brings it back. A time further off than a chick ever lasts can only be another world's clock (a nap):
 * it has run out.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ThrowableChicks {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String TAG = "dungeontrain:throwable_chick";
    private static final String MOB = "mob", UNTIL = "until", TICKS = "ticks";
    /** How often a chick checks whether its time is up, in ticks. */
    private static final int CHECK_EVERY = 10;
    /** A vanilla chick's age: it takes this long to grow up. */
    private static final int BABY_AGE = -24000;

    private ThrowableChicks() {}

    /** Whether an egg may change this mob: never a boss, PlayerMob, pet, named, leashed, riding or ridden mob. */
    static boolean changeable(Mob mob) {
        if (!mob.isAlive() || mob instanceof Chicken) return false;
        if (!ConvertMobEvents.convertible(mob)) return false;
        if (mob.getPersistentData().contains(ConvertMobEvents.TAG)) return false;
        return !mob.hasCustomName() && !mob.isPassenger() && !mob.isVehicle() && !mob.isLeashed();
    }

    /** Swaps {@code mob} for a baby chicken for {@code ticks}. Returns whether it did. */
    static boolean chickify(ServerLevel level, Mob mob, int ticks) {
        if (ticks <= 0 || !changeable(mob)) return false;
        CompoundTag saved = new CompoundTag();
        if (!mob.saveAsPassenger(saved)) return false;
        Chicken chick = EntityType.CHICKEN.create(level);
        if (chick == null) return false;
        chick.setAge(BABY_AGE);
        chick.moveTo(mob.getX(), mob.getY(), mob.getZ(), mob.getYRot(), mob.getXRot());
        chick.setYHeadRot(mob.getYHeadRot());
        chick.setPersistenceRequired();
        CompoundTag tag = new CompoundTag();
        tag.put(MOB, saved);
        tag.putLong(UNTIL, level.getGameTime() + ticks);
        tag.putInt(TICKS, ticks);
        chick.getPersistentData().put(TAG, tag);
        mob.discard();
        if (!level.addFreshEntity(chick)) {
            LOGGER.warn("Throwables: no room for the chick of {}", mob.getType());
            restore(level, chick, tag);
            return false;
        }
        poof(level, chick);
        return true;
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Chicken chick) || chick.tickCount % CHECK_EVERY != 0) return;
        if (!(chick.level() instanceof ServerLevel level) || !chick.isAlive()) return;
        CompoundTag tag = chick.getPersistentData().getCompound(TAG);
        if (tag.isEmpty()) return;
        if (!timeUp(tag.getLong(UNTIL), tag.getInt(TICKS), level.getGameTime())) return;
        restore(level, chick, tag);
    }

    /** Whether a chick made to last {@code ticks}, due back at {@code until}, is due at {@code now}. */
    static boolean timeUp(long until, int ticks, long now) {
        long left = until - now;
        return left <= 0 || left > ticks;
    }

    /** Brings the saved mob back where the chick stands, if it fits there; otherwise tries again later. */
    private static void restore(ServerLevel level, Chicken chick, CompoundTag tag) {
        CompoundTag saved = tag.getCompound(MOB);
        Entity original = EntityType.loadEntityRecursive(saved, level, e -> {
            e.moveTo(chick.getX(), chick.getY(), chick.getZ(), e.getYRot(), e.getXRot());
            return e;
        });
        if (original == null) { // its type is gone (a mod removed): the chick stays a chick
            LOGGER.warn("Throwables: could not bring back {}", saved.getString("id"));
            chick.getPersistentData().remove(TAG);
            return;
        }
        if (!level.noCollision(original, original.getBoundingBox())) return; // no room yet
        chick.discard();
        if (!level.addFreshEntity(original)) {
            LOGGER.warn("Throwables: could not bring back {} ({})", original.getType(), original.getUUID());
            return;
        }
        poof(level, original);
    }

    private static void poof(ServerLevel level, Entity at) {
        level.sendParticles(ParticleTypes.POOF, at.getX(), at.getY() + at.getBbHeight() / 2, at.getZ(),
            12, at.getBbWidth() / 2, at.getBbHeight() / 2, at.getBbWidth() / 2, 0.02);
        level.playSound(null, at.getX(), at.getY(), at.getZ(), SoundEvents.CHICKEN_EGG, SoundSource.NEUTRAL, 1.0f, 1.2f);
    }
}
