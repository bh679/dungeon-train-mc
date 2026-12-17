package games.brennan.dungeontrain.perks;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.ModBlocks;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.UUID;

/**
 * The cosmic carpet: a Constellation Window put at the player's feet. Cosmic apples no longer place it
 * (the sky now opens and closes with where the player looks, client side); this still takes away a
 * carpet an earlier version left in a save. Once placed it is taken away the first
 * time they step out of it after putting a perk point in (from the sky or the menu), and on death or
 * logout. On a carriage it goes into the carriage's plot, so it rides with the train.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ConstellationWindowPlacement {

    private static final Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    private ConstellationWindowPlacement() {}

    /**
     * Put the window (the cosmic carpet) at the player's feet. The apple never opens the menu, so this
     * tries hard: the feet cell when it is free; else on top of a block there less than a block tall (a
     * slab, a pressure plate); else, when something with no body stands there (a flower, a torch), that
     * thing is lifted out and put back when the window goes;
     * else the nearest free floor within {@link #SEARCH} blocks. False only when none of those work.
     * A new apple is new points to spend, so the window it leaves (new, or the one already underfoot)
     * waits for a fresh spend before it goes.
     */
    public static boolean place(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        SubLevel frame = PlayerFrame.of(player); // on the train: in its carriage; off it: the world
        BlockPos cell = settle(level, cellOf(frame, player));
        UUID frameId = frame == null ? null : frame.getUniqueId();
        BlockState here = level.getBlockState(cell);
        ConstellationWindowSpot old = spot(player);
        if (here.is(ModBlocks.CONSTELLATION_WINDOW.get())) {
            // Already standing on a window (this apple's last one, or any other): it is this one now.
            boolean same = old.placed() && old.pos() == cell.asLong()
                && old.dimension().equals(level.dimension())
                && old.subLevel().equals(java.util.Optional.ofNullable(frameId));
            if (old.placed() && !same) remove(player);
            remember(player, level, frameId, cell, same ? old.replaced().orElse(null) : null);
            return true;
        }
        BlockState replaced = null;
        if (!fits(level, cell) && sitsOnTop(level, cell, here) && fits(level, cell.above())) {
            // a slab, a pressure plate: the carpet goes on top of it, and draws down onto its top
            cell = cell.above();
        } else if (!fits(level, cell)) {
            if (swappable(level, cell, here)) {
                replaced = here;
            } else {
                BlockPos near = nearestFloor(level, cell);
                if (near == null) {
                    LOGGER.info("[DungeonTrain] No room for a constellation window near {}'s feet ({} in {}): {}",
                        player.getGameProfile().getName(), cell, frameId == null ? "the world" : "carriage " + frameId, here);
                    return false;
                }
                cell = near;
            }
        }
        remove(player);
        if (!level.setBlock(cell, ModBlocks.CONSTELLATION_WINDOW.get().defaultBlockState(), Block.UPDATE_ALL)) {
            LOGGER.info("[DungeonTrain] Could not set a constellation window at {} for {}", cell, player.getGameProfile().getName());
            return false;
        }
        remember(player, level, frameId, cell, replaced);
        return true;
    }

    /** How far from the feet the window may go when the feet cell will not take it. */
    static final int SEARCH = 2;

    /** How far below the feet the window may drop to reach the floor. */
    static final int SETTLE = 3;

    /**
     * The cell the window rests in. A player standing on the edge of something taller (a chest, a
     * step, a raised deck) has their feet cell over the open space in front, so the window drops to the
     * floor there, up to {@link #SETTLE} cells: onto a carpet or slab (which it then draws down onto),
     * or into a flower or torch it lifts out. No floor that close (off the train, over a drop): the feet.
     */
    private static BlockPos settle(ServerLevel level, BlockPos feet) {
        if (!fits(level, feet)) return feet;
        int drop = settleDrop(d -> fits(level, feet.below(d)), SETTLE);
        BlockPos cell = feet.below(drop);
        BlockPos below = cell.below();
        BlockState under = level.getBlockState(below);
        if (drop > 0 && swappable(level, below, under) && !sitsOnTop(level, below, under)) return below;
        return cell;
    }

    /**
     * How many cells to drop: the run of empty cells under the feet ({@code empty.test(d)}: is the cell
     * {@code d} below empty?), when something ends it within {@code max}; else 0, the feet.
     */
    static int settleDrop(java.util.function.IntPredicate empty, int max) {
        for (int d = 1; d <= max + 1; d++) {
            if (!empty.test(d)) return d - 1;
        }
        return 0;
    }

    /** Room for a window: nothing there but air or something that gives way, and no water. */
    private static boolean fits(ServerLevel level, BlockPos cell) {
        BlockState state = level.getBlockState(cell);
        return state.canBeReplaced() && state.getFluidState().isEmpty();
    }

    /**
     * A block less than a block tall the carpet can sit on: one you stand on (a slab, a snow layer),
     * or one flat on the floor you stand in (a pressure plate, a carpet), up to {@link #FLAT} tall.
     */
    private static boolean sitsOnTop(ServerLevel level, BlockPos cell, BlockState state) {
        net.minecraft.world.phys.shapes.VoxelShape shape = state.getShape(level, cell);
        if (shape.isEmpty()) return false;
        return sitsOnTop(shape.max(net.minecraft.core.Direction.Axis.Y), !state.getCollisionShape(level, cell).isEmpty());
    }

    /** {@code top}: the block's height; {@code solid}: whether it can be stood on. */
    static boolean sitsOnTop(double top, boolean solid) {
        return top > 0 && top < 1 && (solid || top <= FLAT);
    }

    /** How tall a block you walk through may be and still take a carpet on top: flat things only. */
    static final double FLAT = 0.25;

    /** Something small the player stands in, with no body and nothing stored: lifted out, put back later. */
    private static boolean swappable(ServerLevel level, BlockPos cell, BlockState state) {
        return !state.hasBlockEntity() && state.getFluidState().isEmpty()
            && state.getCollisionShape(level, cell).isEmpty() && state.getDestroySpeed(level, cell) >= 0;
    }

    /** The nearest cell within {@link #SEARCH} of {@code feet}, same height, with room and a floor under it. */
    private static BlockPos nearestFloor(ServerLevel level, BlockPos feet) {
        for (int[] o : AROUND) {
            BlockPos at = feet.offset(o[0], 0, o[1]);
            if (fits(level, at) && level.getBlockState(at.below()).isFaceSturdy(level, at.below(), net.minecraft.core.Direction.UP)) {
                return at;
            }
        }
        return null;
    }

    /** Offsets round the feet, nearest first. */
    private static final int[][] AROUND = aroundOffsets(SEARCH);

    static int[][] aroundOffsets(int reach) {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) if (dx != 0 || dz != 0) out.add(new int[] {dx, dz});
        }
        out.sort(java.util.Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
        return out.toArray(new int[0][]);
    }

    private static void remember(ServerPlayer player, ServerLevel level, UUID frameId, BlockPos cell, BlockState replaced) {
        player.setData(ModDataAttachments.CONSTELLATION_WINDOW.get(),
            ConstellationWindowSpot.at(level.dimension(), frameId, cell.asLong(), replaced));
    }

    /** A perk point went in: the window goes once the player steps out. */
    public static void markSpent(ServerPlayer player) {
        ConstellationWindowSpot s = spot(player);
        if (s.placed() && !s.spent()) player.setData(ModDataAttachments.CONSTELLATION_WINDOW.get(), s.withSpent());
    }

    /** Take the window away (if it is still there) and forget it. */
    public static void remove(ServerPlayer player) {
        remove(player, false);
    }

    /**
     * As {@link #remove(ServerPlayer)}; with {@code keepIfUnloaded}, a window whose cell is not loaded (a login,
     * before the chunks around the player have come in) is kept, marked spent, for {@link #onTick} to take away
     * once it loads, rather than forgotten in place.
     */
    private static void remove(ServerPlayer player, boolean keepIfUnloaded) {
        ConstellationWindowSpot s = spot(player);
        if (!s.placed()) return;
        // Its own dimension, whichever the player is in now. A carriage that has gone takes its plot cell
        // with it; only clear a loaded cell that still holds ours (an unloaded one is never loaded for this).
        ServerLevel level = player.server.getLevel(s.dimension());
        BlockPos pos = BlockPos.of(s.pos());
        if (level != null && (s.subLevel().isEmpty() || subLevel(level, s.subLevel().get()) != null)
                && level.isLoaded(pos) && isWindow(level, s)) {
            // put back what it stood in for (a pressure plate, say), else air
            level.setBlock(pos, s.replaced().orElse(Blocks.AIR.defaultBlockState()), Block.UPDATE_ALL);
        } else if (keepIfUnloaded && level != null && !level.isLoaded(pos)) {
            player.setData(ModDataAttachments.CONSTELLATION_WINDOW.get(), s.withSpent());
            return;
        }
        player.setData(ModDataAttachments.CONSTELLATION_WINDOW.get(), ConstellationWindowSpot.NONE);
    }

    static ConstellationWindowSpot spot(ServerPlayer player) {
        return player.getData(ModDataAttachments.CONSTELLATION_WINDOW.get());
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ConstellationWindowSpot s = spot(player);
        if (!s.placed()) return;
        ServerLevel level = player.serverLevel();
        if (!level.dimension().equals(s.dimension())) { // went through a portal: the window stays behind, so goes
            remove(player);
            return;
        }
        if (s.subLevel().isPresent() && subLevel(level, s.subLevel().get()) == null) {
            player.setData(ModDataAttachments.CONSTELLATION_WINDOW.get(), ConstellationWindowSpot.NONE);
            return;
        }
        if (!level.isLoaded(BlockPos.of(s.pos()))) return; // out of loaded range: wait, never load it for this
        if (!isWindow(level, s)) { // broken or replaced: nothing left to take away
            restoreIfMined(level, s);
            player.setData(ModDataAttachments.CONSTELLATION_WINDOW.get(), ConstellationWindowSpot.NONE);
            return;
        }
        if (ConstellationWindowSpot.shouldRemove(s, inCell(player, s))) remove(player);
    }

    /**
     * The carpet was mined (its cell is air now): put back what it stood in for (a flower, a torch), so
     * breaking the carpet never takes that too. A cell something else has filled is left alone.
     */
    private static void restoreIfMined(ServerLevel level, ConstellationWindowSpot s) {
        if (s.replaced().isEmpty()) return;
        if (s.subLevel().isPresent() && subLevel(level, s.subLevel().get()) == null) return;
        BlockPos pos = BlockPos.of(s.pos());
        if (!level.dimension().equals(s.dimension()) || !level.isLoaded(pos)) return;
        if (level.getBlockState(pos).isAir()) level.setBlock(pos, s.replaced().get(), Block.UPDATE_ALL);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) safeRemove(player, true); // an unloaded one waits for the next login
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) safeRemove(player, true); // left by a crash
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) safeRemove(player, false);
    }

    private static void safeRemove(ServerPlayer player, boolean keepIfUnloaded) {
        try {
            remove(player, keepIfUnloaded);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not remove {}'s constellation window", player.getGameProfile().getName(), e);
            player.setData(ModDataAttachments.CONSTELLATION_WINDOW.get(), ConstellationWindowSpot.NONE);
        }
    }

    private static boolean isWindow(ServerLevel level, ConstellationWindowSpot s) {
        return level.getBlockState(BlockPos.of(s.pos())).is(ModBlocks.CONSTELLATION_WINDOW.get());
    }

    /**
     * The body as the carpet counts it: widened by {@link games.brennan.dungeontrain.perks.block.ConstellationBlocks#CARPET_REACH}
     * on X and Z, so the carpet stays while the player is anywhere in the 2x2 square centred on it.
     */
    static AABB reachOf(AABB body) {
        double r = games.brennan.dungeontrain.perks.block.ConstellationBlocks.CARPET_REACH;
        return body.inflate(r, 0, r).deflate(1.0e-3);
    }

    /** Is the player in the window's 2x2 area, at its level (in the carriage's frame when it has one)? */
    private static boolean inCell(ServerPlayer player, ConstellationWindowSpot s) {
        BlockPos pos = BlockPos.of(s.pos());
        AABB cell = new AABB(pos);
        AABB body = reachOf(player.getBoundingBox());
        if (s.subLevel().isEmpty()) return body.intersects(cell);
        SubLevel sub = subLevel(player.serverLevel(), s.subLevel().get());
        if (sub == null) return false;
        Pose3dc pose = sub.logicalPose();
        // The body's box carried into the plot: the eight corners' bounds (carriages don't roll).
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int c = 0; c < 8; c++) {
            Vector3d p = pose.transformPositionInverse(new Vector3d(
                (c & 1) == 0 ? body.minX : body.maxX,
                (c & 2) == 0 ? body.minY : body.maxY,
                (c & 4) == 0 ? body.minZ : body.maxZ));
            minX = Math.min(minX, p.x); maxX = Math.max(maxX, p.x);
            minY = Math.min(minY, p.y); maxY = Math.max(maxY, p.y);
            minZ = Math.min(minZ, p.z); maxZ = Math.max(maxZ, p.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ).intersects(cell);
    }

    private static BlockPos cellOf(SubLevel frame, ServerPlayer player) {
        if (frame == null) return player.blockPosition();
        Vector3d local = frame.logicalPose().transformPositionInverse(new Vector3d(player.getX(), player.getY() + 0.01, player.getZ()));
        return BlockPos.containing(local.x, local.y, local.z);
    }

    private static SubLevel subLevel(ServerLevel level, UUID id) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return null;
        SubLevel sub = container.getSubLevel(id);
        return sub == null || sub.isRemoved() ? null : sub;
    }
}
