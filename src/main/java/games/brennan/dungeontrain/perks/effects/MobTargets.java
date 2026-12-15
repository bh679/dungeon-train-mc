package games.brennan.dungeontrain.perks.effects;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Creeper;

import javax.annotation.Nullable;
import java.util.Optional;

/** Whom a mob is attacking, and making it stop, whether it keeps its target in a field or in its brain. */
public final class MobTargets {

    private MobTargets() {}

    /** The mob's attack target, or null. */
    @Nullable
    public static LivingEntity current(Mob mob) {
        LivingEntity target = mob.getTarget();
        if (target != null) return target;
        Brain<?> brain = mob.getBrain();
        return brain.hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
            ? brain.getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null) : null;
    }

    public static <T> boolean remembers(Brain<?> brain, MemoryModuleType<? extends T> type, T value) {
        if (!brain.hasMemoryValue(type)) return false;
        Optional<? extends T> memory = brain.getMemory(type);
        return memory.isPresent() && memory.get().equals(value);
    }

    /** Stops the mob attacking {@code target}; other targets, and any anger it holds, stay. */
    public static void letGo(Mob mob, LivingEntity target) {
        Brain<?> brain = mob.getBrain();
        boolean targeted = mob.getTarget() == target;
        if (remembers(brain, MemoryModuleType.ATTACK_TARGET, target)) brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
        // a lit creeper's swell goal keeps its own copy of the target: put the fuse out by hand
        if (mob instanceof Creeper creeper && (targeted || mob.getTarget() == null)) creeper.setSwellDir(-1);
        if (!targeted) return;
        mob.setTarget(null);
        mob.setAggressive(false);
        mob.getNavigation().stop();
    }
}
