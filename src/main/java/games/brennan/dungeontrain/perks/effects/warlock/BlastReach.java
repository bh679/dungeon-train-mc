package games.brennan.dungeontrain.perks.effects.warlock;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import net.minecraft.world.level.Explosion;

import java.util.ArrayList;
import java.util.List;

/**
 * Vanilla's explosion damage, remembering which living things the blast reached. Something wholly behind
 * a wall still takes vanilla's 1 point of damage but doesn't count as reached.
 */
final class BlastReach extends EntityBasedExplosionDamageCalculator {

    private final List<LivingEntity> reached = new ArrayList<>();

    BlastReach(Entity source) {
        super(source);
    }

    @Override
    public float getEntityDamageAmount(Explosion explosion, Entity entity) {
        if (entity instanceof LivingEntity living && Explosion.getSeenPercent(explosion.center(), entity) > 0f) {
            reached.add(living);
        }
        return super.getEntityDamageAmount(explosion, entity);
    }

    List<LivingEntity> reached() {
        return List.copyOf(reached);
    }
}
