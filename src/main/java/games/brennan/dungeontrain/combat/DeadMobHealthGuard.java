package games.brennan.dungeontrain.combat;

import com.mojang.logging.LogUtils;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A mob that has died stays dead: health given to it after {@code die()} is ignored.
 *
 * <p>Luminous Monsters' Revenant Skeleton "steals life": whenever its damage lands it calls
 * {@code setHealth(getHealth() + amount)} on itself, with no alive check. An arrow still in flight
 * when the Revenant is killed therefore lands and brings it back at a few hearts. Vanilla never resets
 * {@code deathTime}, so the revived mob walks on frozen part-way through its fall, red-tinted, until it
 * is killed a second time (Ash, 0.2319.0).</p>
 *
 * <p>Vanilla sets {@code LivingEntity.dead} only inside {@code die()}, after the death event went
 * through. A death that a totem or Save Ally cancels never sets it, so those saves are unaffected.
 * Players are left out: their death and respawn have their own flow.</p>
 */
public final class DeadMobHealthGuard {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final AtomicBoolean LOGGED_FIRST = new AtomicBoolean();

    private DeadMobHealthGuard() {}

    /** The rule, factored out so it can be tested without a server. */
    public static boolean refuses(boolean isPlayer, boolean dead, float newHealth) {
        return !isPlayer && dead && newHealth > 0.0F;
    }

    /** Logs a refused heal: the first of the session at INFO, the rest at DEBUG. */
    public static void logRefused(LivingEntity entity, float newHealth) {
        if (LOGGED_FIRST.compareAndSet(false, true)) {
            LOGGER.info("[DungeonTrain] Kept a dead mob dead: ignored {} health for {} (first this session; later ones at debug)",
                newHealth, entity);
        } else {
            LOGGER.debug("[DungeonTrain] Kept a dead mob dead: ignored {} health for {}", newHealth, entity);
        }
    }
}
