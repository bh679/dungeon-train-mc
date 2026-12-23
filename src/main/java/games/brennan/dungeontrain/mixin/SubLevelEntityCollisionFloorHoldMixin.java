package games.brennan.dungeontrain.mixin;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.math.LevelReusedVectors;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.entity_collision.SubLevelEntityCollision;
import dev.ryanhcode.sable.sublevel.entity_collision.SubLevelEntityCollision.CollisionInfo;
import dev.ryanhcode.sable.util.LevelAccelerator;
import games.brennan.dungeontrain.ship.sable.EmbeddedFloorHold;
import games.brennan.dungeontrain.ship.sable.NoSyncLoadChunkAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * Applies {@link EmbeddedFloorHold} to what Sable's collision sweep returns, so a carriage block
 * that comes back inside a player or mob can't drop them through the floor.
 *
 * <p>Runs after the sweep rather than inside its loop. Sable sweeps before vanilla's own ground
 * collision, so every mob standing on the ground gets here with gravity still in its motion, every
 * tick. {@code firstCollisions} is what sends the ones away from a carriage home: Sable sets it on
 * every sweep it runs and leaves it null when no carriage was within a block of the move.
 * ({@code trackingSubLevel} won't do, a sweep can end with it cleared.) Sable skips
 * {@link ServerPlayer} and so does this: the client decides where a player stands.</p>
 *
 * <p>{@code remap = false}: the class and {@code collide} are Sable's own names. Checked against
 * {@code sable-2.0.6+mc1.21.1}. <b>Re-verify on any {@code sable_version} bump</b>, including that
 * {@code firstCollisions} is null only when nothing was swept.</p>
 */
@Mixin(value = SubLevelEntityCollision.class, remap = false)
public abstract class SubLevelEntityCollisionFloorHoldMixin {

    /** Sinking slower than this per tick is the sweep settling on a surface, not a fall. */
    @Unique
    private static final double DUNGEONTRAIN$SETTLING = 1.0E-4;
    /** Only carriages standing upright: "down" has to mean down in the carriage too. */
    @Unique
    private static final double DUNGEONTRAIN$UPRIGHT = 0.999;

    @Inject(method = "collide", at = @At("RETURN"))
    private static void dungeontrain$holdFloorWhenEmbedded(
            final Entity entity,
            final Vec3 motion,
            final Vec3 velocity,
            final LevelReusedVectors sink,
            final CallbackInfoReturnable<CollisionInfo> cir
    ) {
        final CollisionInfo info = cir.getReturnValue();
        if (info == null || info.motion == null || info.motion.y >= -DUNGEONTRAIN$SETTLING) return;
        if (info.firstCollisions == null) return;
        if (!(entity instanceof LivingEntity) || entity instanceof ServerPlayer) return;

        final LevelAccelerator blocks = new LevelAccelerator(entity.level());
        ((NoSyncLoadChunkAccess) (Object) blocks).dungeontrain$setNoSyncLoad(true);
        for (final SubLevel sub : Sable.HELPER.getAllIntersecting(entity.level(), dungeontrain$sweep(entity, info))) {
            final double held = dungeontrain$heldMotionY(entity, info.motion.y, sub, blocks);
            if (held <= info.motion.y) continue;
            info.motion = new Vec3(info.motion.x, held, info.motion.z);
            info.verticalCollision = true;
            info.verticalCollisionBelow = true;
            info.trackingSubLevel = sub;
            entity.setOnGround(true);
        }
    }

    @Unique
    private static BoundingBox3d dungeontrain$sweep(
            final Entity entity, final CollisionInfo info) {
        return new BoundingBox3d(
                entity.getBoundingBox().expandTowards(info.motion).inflate(1.0));
    }

    @Unique
    private static double dungeontrain$heldMotionY(
            final Entity entity, final double motionY, final SubLevel sub, final LevelAccelerator blocks) {
        // The entity still stands where the last pose left it; the sweep carries it to the new one.
        final Pose3dc pose = sub.lastPose();
        if (pose.transformNormalInverse(new Vector3d(0.0, 1.0, 0.0)).y < DUNGEONTRAIN$UPRIGHT) return motionY;

        final Vector3d feet = pose.transformPositionInverse(new Vector3d(entity.getX(), entity.getY(), entity.getZ()));
        final double half = entity.getBbWidth() / 2.0;
        final AABB box = new AABB(feet.x - half, feet.y, feet.z - half,
                feet.x + half, feet.y + entity.getBbHeight(), feet.z + half);
        return EmbeddedFloorHold.hold(box, motionY, dungeontrain$solidsAround(blocks, box, motionY));
    }

    @Unique
    private static List<AABB> dungeontrain$solidsAround(
            final LevelAccelerator blocks, final AABB box, final double motionY) {
        final List<AABB> solids = new ArrayList<>();
        // One extra row down: fences and walls stand taller than their own cell.
        for (final BlockPos pos : BlockPos.betweenClosed(
                BlockPos.containing(box.minX, box.minY + motionY - 1.0, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            final BlockState state = blocks.getBlockState(pos);
            // Scaffolding is meant to be stood inside and sunk through.
            if (state.isAir() || state.getBlock() instanceof ScaffoldingBlock) continue;
            for (final AABB part : state.getCollisionShape(blocks, pos).toAabbs()) {
                solids.add(part.move(pos));
            }
        }
        return solids;
    }
}
