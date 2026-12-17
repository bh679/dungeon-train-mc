package games.brennan.dungeontrain.perks.effects.warlock;

import games.brennan.dungeontrain.perks.PerksMod;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.LevelPoseProviderExtension;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3d;

import java.util.List;
import java.util.function.Predicate;

/**
 * What stops Sacrificial Lightning on its way from the caster's eye to a mob. Blocks with no collision
 * (torches, plants) and blocks with gaps in them ({@link #PASSES}: bars, grates, leaves) don't; any other
 * block does only where it is solid, so a ray under a fence's rails or past a slab is clear. Client and server
 * share the rule, so a cast the client starts isn't dropped by the server.
 *
 * <p>The blocks are walked here rather than by {@code Level.clip} with a {@code ClipContext} of our own:
 * Sable rebuilds the context for each ship it looks in, which would lose the rule on the train.</p>
 */
public final class LightningPath {

    /** Blocks with gaps in them, which lightning passes whatever their outline. */
    public static final TagKey<Block> PASSES = TagKey.create(Registries.BLOCK,
        ResourceLocation.fromNamespaceAndPath(PerksMod.NAMESPACE, "lightning_passes"));

    /** Aim points sit this fraction of the way from the middle of the target's box to its sides. */
    private static final double AIM_SPREAD = 0.8;

    private LightningPath() {}

    /** Whether nothing stops lightning between two points in the world, the train's blocks included. */
    public static boolean clear(Level level, Vec3 eye, Vec3 aim) {
        // someone seated on a ship is held in its own space, as Sable's own clip allows for
        Vec3 from = Sable.HELPER.projectOutOfSubLevel(level, eye);
        Vec3 to = Sable.HELPER.projectOutOfSubLevel(level, aim);
        Predicate<BlockState> passes = state -> state.is(PASSES);
        if (!clearBlocks(level, from, to, passes)) return false;
        for (SubLevel ship : Sable.HELPER.getAllIntersecting(level, new BoundingBox3d(new AABB(from, to)))) {
            Pose3dc pose = level instanceof LevelPoseProviderExtension poses
                ? poses.sable$getPose(ship) : ship.logicalPose();
            if (!clearBlocks(ship.getLevel(), toShip(pose, from), toShip(pose, to), passes)) return false;
        }
        return true;
    }

    /**
     * Whether a caster at {@code eye} looking along {@code look} can strike {@code target}: where they look,
     * or any part of the target, is in the open. Deliberately kinder than the client's single ray, as the
     * two sides never agree exactly on where a moving mob is.
     */
    static boolean reaches(Level level, Vec3 eye, Vec3 look, double range, Entity target) {
        AABB box = target.getBoundingBox();
        Vec3 lookedAt = box.inflate(target.getPickRadius()).clip(eye, eye.add(look.scale(range))).orElse(null);
        if (lookedAt != null && clear(level, eye, lookedAt)) return true;
        for (Vec3 point : aimPoints(box)) if (clear(level, eye, point)) return true;
        return false;
    }

    /** The middle of the box, then towards its top, bottom and each corner at three heights. */
    static List<Vec3> aimPoints(AABB box) {
        Vec3 mid = box.getCenter();
        double x = box.getXsize() / 2 * AIM_SPREAD, y = box.getYsize() / 2 * AIM_SPREAD, z = box.getZsize() / 2 * AIM_SPREAD;
        return List.of(mid, mid.add(0, y, 0), mid.add(0, -y, 0),
            mid.add(x, 0, z), mid.add(x, 0, -z), mid.add(-x, 0, z), mid.add(-x, 0, -z),
            mid.add(x, y, z), mid.add(x, y, -z), mid.add(-x, y, z), mid.add(-x, y, -z),
            mid.add(x, -y, z), mid.add(x, -y, -z), mid.add(-x, -y, z), mid.add(-x, -y, -z));
    }

    /** As {@link #clear}, in one block space; {@code passes} is the blocks with gaps. */
    static boolean clearBlocks(BlockGetter blocks, Vec3 from, Vec3 to, Predicate<BlockState> passes) {
        return BlockGetter.traverseBlocks(from, to, blocks,
            (getter, pos) -> stops(getter, pos, from, to, passes) ? Boolean.FALSE : null,
            getter -> Boolean.TRUE);
    }

    /** The outline, not the collision shape, is what is hit: a fence collides half a block above itself. */
    private static boolean stops(BlockGetter blocks, BlockPos pos, Vec3 from, Vec3 to, Predicate<BlockState> passes) {
        BlockState state = blocks.getBlockState(pos);
        if (state.isAir() || passes.test(state)) return false;
        if (state.getCollisionShape(blocks, pos, CollisionContext.empty()).isEmpty()) return false;
        return solidPart(state, blocks, pos).clip(from, to, pos) != null;
    }

    /** A fence's outline is a sheet down to the ground; its occlusion shape has only the posts and rails. */
    private static VoxelShape solidPart(BlockState state, BlockGetter blocks, BlockPos pos) {
        boolean railed = state.getBlock() instanceof FenceBlock || state.getBlock() instanceof FenceGateBlock;
        return railed ? state.getOcclusionShape(blocks, pos) : state.getShape(blocks, pos, CollisionContext.empty());
    }

    private static Vec3 toShip(Pose3dc pose, Vec3 world) {
        Vector3d local = pose.transformPositionInverse(new Vector3d(world.x, world.y, world.z));
        return new Vec3(local.x, local.y, local.z);
    }
}
