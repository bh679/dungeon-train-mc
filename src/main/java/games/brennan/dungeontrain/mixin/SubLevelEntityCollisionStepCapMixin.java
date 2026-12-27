package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.ryanhcode.sable.api.math.LevelReusedVectors;
import dev.ryanhcode.sable.api.math.OrientedBoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.entity_collision.SubLevelEntityCollision;
import dev.ryanhcode.sable.sublevel.entity_collision.SubLevelEntityCollision.CollisionInfo;
import dev.ryanhcode.sable.util.LevelAccelerator;
import games.brennan.dungeontrain.ship.sable.StepUpBudget;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Holds Sable's step-up to one step height per sweep ({@link StepUpBudget}), so a mob knocked or
 * running fast into a carriage wall isn't lifted through the ceiling.
 *
 * <p>A step past the limit is undone and reported as "no step", which makes Sable treat the wall as
 * a wall. Players are left alone: they move on their own client.</p>
 *
 * <p>{@code remap = false}: {@code collide} and {@code tryStepUp} are Sable's own names. Checked
 * against {@code sable-2.0.6+mc1.21.1}, where {@code tryStepUp} is called only from {@code collide}
 * and {@code collisionMotion} is all it changes that outlives the call. <b>Re-verify on any
 * {@code sable_version} bump.</b></p>
 */
@Mixin(value = SubLevelEntityCollision.class, remap = false)
public abstract class SubLevelEntityCollisionStepCapMixin {

    /** Per thread: in singleplayer the client and the server sweep at the same time. */
    @Unique
    private static final ThreadLocal<StepUpBudget> DUNGEONTRAIN$STEP_BUDGET =
            ThreadLocal.withInitial(StepUpBudget::new);

    @Inject(method = "collide", at = @At("HEAD"))
    private static void dungeontrain$newStepBudget(
            final Entity entity,
            final Vec3 motion,
            final Vec3 velocity,
            final LevelReusedVectors sink,
            final CallbackInfoReturnable<CollisionInfo> cir
    ) {
        DUNGEONTRAIN$STEP_BUDGET.get().reset();
    }

    @WrapMethod(method = "tryStepUp")
    private static boolean dungeontrain$capStepUp(
            final Entity entity,
            final LevelAccelerator accel,
            final LevelReusedVectors sink,
            final Pose3dc subLevelPose,
            final Iterable<BlockPos> blocks,
            final Vector3dc entityBoundsCenter,
            final AABB entityBounds,
            final OrientedBoundingBox3d entityBoundsOBB,
            final OrientedBoundingBox3d cubeOBB,
            final Vector3dc maxMTV,
            final Vector3dc normalizedMTV,
            final Vector3d collisionMotion,
            final Operation<Boolean> original
    ) {
        final double x = collisionMotion.x;
        final double y = collisionMotion.y;
        final double z = collisionMotion.z;
        final boolean stepped = original.call(entity, accel, sink, subLevelPose, blocks, entityBoundsCenter,
                entityBounds, entityBoundsOBB, cubeOBB, maxMTV, normalizedMTV, collisionMotion);
        if (!stepped || entity instanceof Player) return stepped;
        if (DUNGEONTRAIN$STEP_BUDGET.get().take(collisionMotion.y - y, entity.maxUpStep())) return true;
        collisionMotion.set(x, y, z);
        return false;
    }
}
