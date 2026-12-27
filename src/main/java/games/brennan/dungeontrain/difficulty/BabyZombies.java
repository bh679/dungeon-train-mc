package games.brennan.dungeontrain.difficulty;

import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.monster.Zombie;
import org.jetbrains.annotations.Nullable;

/**
 * How often a zombie placed on the train is a baby: never before {@link #START_LEVEL}, then a little more
 * often each level until {@link #FULL_LEVEL}, where vanilla's own rate (5%) applies. Covers the whole zombie
 * family. A zombie held back here is an adult instead.
 */
public final class BabyZombies {

    /** First difficulty level a zombie on the train may be a baby. */
    static final int START_LEVEL = 10;

    /** Difficulty level from which babies are as common as in vanilla. */
    static final int FULL_LEVEL = 50;

    private BabyZombies() {}

    /**
     * The group data to give {@code mob}'s {@code finalizeSpawn} at difficulty {@code level}. {@code null}
     * leaves the choice to vanilla: any other mob, or a zombie from {@link #FULL_LEVEL} on. Decided before the
     * spawn rather than undone after it, because vanilla puts some babies on a chicken it adds to the world.
     */
    @Nullable
    public static SpawnGroupData groupDataFor(Mob mob, int level, RandomSource rng) {
        if (!(mob instanceof Zombie) || level >= FULL_LEVEL) return null;
        boolean baby = Zombie.getSpawnAsBabyOdds(rng) && rng.nextDouble() < share(level);
        return new Zombie.ZombieGroupData(baby, true);
    }

    /** Part (0 to 1) of vanilla's baby rate that applies at {@code level}. */
    static double share(int level) {
        double steps = level - START_LEVEL + 1;
        return Math.max(0.0, Math.min(1.0, steps / (FULL_LEVEL - START_LEVEL + 1)));
    }
}
