package games.brennan.dungeontrain.client.live.cinematic;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;

import java.util.List;

/**
 * Is the player fighting, or about to be? Outside shots never run then: the player may need every
 * frame, and viewers want the fight from the player's eyes.
 *
 * <p>Three signs, all visible on the player's own computer: they were hurt, they hit a mob, or a
 * hostile mob is close.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class CombatWatch {

    /** Quiet this long after the last blow either way before a shot may start (5 s). */
    static final int QUIET_TICKS = 100;
    static final double HOSTILE_RANGE = 10.0;
    private static final int SCAN_EVERY = 10;

    private static long now;
    private static long lastBlow = -QUIET_TICKS;
    private static boolean hostileNear;

    private CombatWatch() {}

    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        if (!event.getEntity().level().isClientSide()) return;
        if (event.getTarget() instanceof Mob) lastBlow = now;
    }

    /** Once per client tick while a stream is live. */
    static void tick(LocalPlayer player) {
        now++;
        if (player.hurtTime > 0) lastBlow = now;
        if (now % SCAN_EVERY != 0) return;
        hostileNear = hostileNear(player.level().getEntitiesOfClass(Mob.class,
            player.getBoundingBox().inflate(HOSTILE_RANGE)), player.getBoundingBox());
    }

    static boolean hostile(Mob mob) {
        return mob instanceof Enemy && mob.isAlive();
    }

    /** Is any of {@code mobs} hostile and close enough to {@code area} to count as a fight coming? */
    static boolean hostileNear(List<Mob> mobs, AABB area) {
        return mobs.stream().anyMatch(mob -> hostile(mob) && inRange(area, mob.getBoundingBox()));
    }

    static boolean inRange(AABB area, AABB mob) {
        return area.inflate(HOSTILE_RANGE).intersects(mob);
    }

    /** No blow either way for five seconds, and no hostile mob within ten blocks. */
    static boolean quiet() {
        return quiet(now, lastBlow, hostileNear);
    }

    static boolean quiet(long nowTick, long lastBlowTick, boolean hostile) {
        return !hostile && nowTick - lastBlowTick >= QUIET_TICKS;
    }
}
