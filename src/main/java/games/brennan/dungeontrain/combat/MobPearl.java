package games.brennan.dungeontrain.combat;

import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import games.brennan.dungeontrain.train.DeckLandingCell;
import games.brennan.dungeontrain.train.NearbyCarriages;
import games.brennan.dungeontrain.train.Trains;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

import java.util.Optional;

/**
 * An ender pearl thrown by a mob ({@link MobPearlGoal}). Players see vanilla's pearl; landing moves the mob to it,
 * unhurt, and out of any block a pearl fits beside but the mob does not.
 *
 * <p>It names no owner, and does the landing itself: VanillaBackport deletes every flying pearl whose owner is not
 * an online player. One that is saved and loaded in flight comes back as a plain pearl that lands and is gone.</p>
 */
final class MobPearl extends ThrownEnderpearl {

    private final Mob thrower;

    MobPearl(ServerLevel level, Mob thrower) {
        super(EntityType.ENDER_PEARL, level);
        this.thrower = thrower;
        setPos(startOf(thrower));
    }

    /** Where a pearl leaves {@code thrower}'s hand. */
    static Vec3 startOf(Mob thrower) {
        return new Vec3(thrower.getX(), thrower.getEyeY() - 0.1, thrower.getZ());
    }

    @Override
    protected boolean canHitEntity(Entity target) {
        // Vanilla leaves the owner out while a throw is leaving it.
        return target != thrower && super.canHitEntity(target);
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (!(level() instanceof ServerLevel level) || !thrower.isAlive() || thrower.level() != level) return;
        if (thrower.isPassenger()) thrower.stopRiding();
        bringThrowerTo(position());
        level.playSound(null, getX(), getY(), getZ(), SoundEvents.PLAYER_TELEPORT, SoundSource.HOSTILE);
        settle(level);
    }

    /** Out of any block the landing left it in: a pearl fits where a mob does not. */
    private void settle(ServerLevel level) {
        thrower.getNavigation().stop();
        Trains.Carriage group = NearbyCarriages.at(level, thrower.getX(), thrower.getY(), thrower.getZ(), CarriageDeck.HORIZONTAL_PADDING);
        if (group != null && group.ship() instanceof SableManagedShip ship) {
            BuildFrame frame = new BuildFrame(level, ship);
            if (!frame.gone() && wedged(frame)) {
                clearCell(frame).ifPresent(cell -> bringThrowerTo(frame.toWorld(Vec3.atBottomCenterOf(cell))));
            }
            return;
        }
        if (level.noCollision(thrower)) return;
        level.findFreePosition(thrower, Shapes.create(thrower.getBoundingBox().inflate(1.0)),
                thrower.getBoundingBox().getCenter(), thrower.getBbWidth(), thrower.getBbHeight(), thrower.getBbWidth())
                .ifPresent(centre -> bringThrowerTo(centre.subtract(0.0, thrower.getBbHeight() / 2.0, 0.0)));
    }

    private void bringThrowerTo(Vec3 to) {
        thrower.teleportTo(to.x, to.y, to.z);
        thrower.resetFallDistance();
    }

    private boolean wedged(BuildFrame frame) {
        AABB world = thrower.getBoundingBox().deflate(1.0e-3);
        AABB box = new AABB(frame.toFrame(world.getMinPosition()), frame.toFrame(world.getMaxPosition()));
        return BlockPos.betweenClosedStream(box).anyMatch(cell -> frame.state(cell)
                .getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs().stream()
                .anyMatch(part -> part.move(cell).intersects(box)));
    }

    private Optional<BlockPos> clearCell(BuildFrame frame) {
        BlockPos at = frame.feetCell(thrower);
        int tall = (int) Math.ceil(thrower.getBbHeight());
        return DeckLandingCell.find(at, at.getY() - 3, at.getY() + 3, at.getY(), cell -> {
            if (!frame.solid(cell.below())) return false;
            for (int up = 0; up < tall; up++) {
                if (frame.solid(cell.above(up)) || !frame.state(cell.above(up)).getFluidState().isEmpty()) return false;
            }
            return true;
        });
    }
}
