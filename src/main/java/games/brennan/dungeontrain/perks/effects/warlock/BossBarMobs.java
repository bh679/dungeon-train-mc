package games.brennan.dungeontrain.perks.effects.warlock;

import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.ElderGuardian;
import net.minecraft.world.entity.monster.warden.Warden;
import net.neoforged.neoforge.common.Tags;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Whether a mob's class shows a boss bar: it, or a superclass below {@link Mob}, holds a
 * {@link ServerBossEvent} field. That catches vanilla's bar bosses and modded ones that skip the
 * {@code c:bosses} tag. Answered once per class and cached; only asked on a Convert Mob attempt or a
 * nether brick throw.
 */
final class BossBarMobs {

    private static final Map<Class<?>, Boolean> CACHE = new ConcurrentHashMap<>();

    private BossBarMobs() {}

    /** A boss: tagged as one, showing a boss bar, or one of vanilla's big four. */
    static boolean isBoss(Mob mob) {
        return mob.getType().is(Tags.EntityTypes.BOSSES) || hasBossBar(mob) || mob instanceof WitherBoss
            || mob instanceof EnderDragon || mob instanceof Warden || mob instanceof ElderGuardian;
    }

    static boolean hasBossBar(Entity entity) {
        return CACHE.computeIfAbsent(entity.getClass(), BossBarMobs::scan);
    }

    /** True when a field declared on {@code type} or a superclass up to (not including) {@link Mob} is a boss event. */
    static boolean scan(Class<?> type) {
        for (Class<?> c = type; c != null && c != Mob.class && c != Entity.class && c != Object.class; c = c.getSuperclass()) {
            try {
                for (Field f : c.getDeclaredFields()) {
                    if (ServerBossEvent.class.isAssignableFrom(f.getType())) return true;
                }
            } catch (LinkageError | SecurityException e) {
                // a class whose fields cannot be read is not judged a boss on that account
                return false;
            }
        }
        return false;
    }
}
