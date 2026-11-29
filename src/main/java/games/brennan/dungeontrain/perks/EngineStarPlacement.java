package games.brennan.dungeontrain.perks;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.ModBlocks;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Eating a cosmic apple puts an Engine Star at the player's feet, over which their perk constellation
 * hangs in 3D (drawn by {@code client/enginestar}). It goes once the player has no perk points left and
 * walks {@link EngineStarSpot#LEAVE_DISTANCE} blocks off it, and on death or logout. On a carriage it goes
 * into the carriage's plot, so it rides with the train. One per player: a new apple moves it.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class EngineStarPlacement {

    private static final Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    /** How far from the feet the star may go when the feet cell will not take it. */
    static final int SEARCH = 2;

    /** How tall a block you walk through may be and still take the star on top: flat things only. */
    static final double FLAT = 0.25;

    private static final int[][] AROUND = aroundOffsets(SEARCH);

    private EngineStarPlacement() {}

    /**
     * Put the star at the player's feet: the feet cell when it is free; else on top of a block there less
     * than a block tall (a slab, a pressure plate); else the nearest free floor within {@link #SEARCH}.
     * False when none of those work, or when the player has nothing unlocked (the star would hold only The
     * Engine), and the caller opens the Perks menu instead.
     */
    public static boolean place(ServerPlayer player) {
        if (Perks.state(player).unlocked().isEmpty()) return false;
        ServerLevel level = player.serverLevel();
        SubLevel frame = Sable.HELPER.getTrackingSubLevel(player);
        if (frame != null && frame.isRemoved()) frame = null;
        UUID frameId = frame == null ? null : frame.getUniqueId();
        BlockPos cell = cellOf(frame, player);
        BlockState here = level.getBlockState(cell);
        EngineStarSpot old = spot(player);
        if (here.is(ModBlocks.ENGINE_STAR.get())) {
            // Already standing on one (this player's last, or anyone's): it is theirs now, unspent.
            if (old.placed() && !sameSpot(old, level, frameId, cell)) remove(player);
            remember(player, level, frameId, cell);
            tagOwner(level, cell, player);
            return true;
        }
        BlockPos target = chooseCell(level, cell, here);
        if (target == null) {
            LOGGER.info("[DungeonTrain] No room for an Engine Star near {}'s feet ({} in {}): {}",
                player.getGameProfile().getName(), cell, frameId == null ? "the world" : "carriage " + frameId, here);
            return false;
        }
        remove(player);
        if (!level.setBlock(target, ModBlocks.ENGINE_STAR.get().defaultBlockState(), Block.UPDATE_ALL)) {
            LOGGER.info("[DungeonTrain] Could not set an Engine Star at {} for {}", target, player.getGameProfile().getName());
            return false;
        }
        remember(player, level, frameId, target);
        tagOwner(level, target, player);
        return true;
    }

    private static BlockPos chooseCell(ServerLevel level, BlockPos cell, BlockState here) {
        if (fits(level, cell)) return cell;
        if (sitsOnTop(level, cell, here) && fits(level, cell.above())) return cell.above();
        return nearestFloor(level, cell);
    }

    private static boolean sameSpot(EngineStarSpot s, ServerLevel level, UUID frameId, BlockPos cell) {
        return s.isAt(level.dimension(), cell.asLong()) && s.subLevel().equals(java.util.Optional.ofNullable(frameId));
    }

    private static void tagOwner(ServerLevel level, BlockPos cell, ServerPlayer player) {
        if (level.getBlockEntity(cell) instanceof games.brennan.dungeontrain.block.entity.EngineStarBlockEntity be) {
            be.setOwner(player.getUUID());
        }
    }

    /** Room for a star: nothing there but air or something that gives way, and no water. */
    private static boolean fits(ServerLevel level, BlockPos cell) {
        BlockState state = level.getBlockState(cell);
        return state.canBeReplaced() && state.getFluidState().isEmpty();
    }

    private static boolean sitsOnTop(ServerLevel level, BlockPos cell, BlockState state) {
        VoxelShape shape = state.getShape(level, cell);
        if (shape.isEmpty()) return false;
        return sitsOnTop(shape.max(Direction.Axis.Y), !state.getCollisionShape(level, cell).isEmpty());
    }

    /** {@code top}: the block's height; {@code solid}: whether it can be stood on. */
    static boolean sitsOnTop(double top, boolean solid) {
        return top > 0 && top < 1 && (solid || top <= FLAT);
    }

    private static BlockPos nearestFloor(ServerLevel level, BlockPos feet) {
        for (int[] o : AROUND) {
            BlockPos at = feet.offset(o[0], 0, o[1]);
            BlockPos below = at.below();
            if (fits(level, at) && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return at;
        }
        return null;
    }

    /** Offsets round the feet, nearest first. */
    static int[][] aroundOffsets(int reach) {
        List<int[]> out = new ArrayList<>();
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) if (dx != 0 || dz != 0) out.add(new int[] {dx, dz});
        }
        out.sort(Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
        return out.toArray(new int[0][]);
    }

    private static void remember(ServerPlayer player, ServerLevel level, UUID frameId, BlockPos cell) {
        player.setData(ModDataAttachments.ENGINE_STAR.get(), EngineStarSpot.at(level.dimension(), frameId, cell.asLong()));
    }

    static EngineStarSpot spot(ServerPlayer player) {
        return player.getData(ModDataAttachments.ENGINE_STAR.get());
    }

    /** A perk point went in: the star goes once the player walks off. */
    public static void markSpent(ServerPlayer player) {
        EngineStarSpot s = spot(player);
        if (s.placed() && !s.spent()) player.setData(ModDataAttachments.ENGINE_STAR.get(), s.withSpent());
    }

    /** Take the star away (if it is still there) and forget it. */
    public static void remove(ServerPlayer player) {
        EngineStarSpot s = spot(player);
        if (!s.placed()) return;
        ServerLevel level = player.server.getLevel(s.dimension());
        // A carriage that has gone takes its plot cell with it; only clear a loaded cell that still holds
        // ours. One left unloaded clears itself when it loads (EngineStarBlockEntity: no spot points at it).
        if (level != null && (s.subLevel().isEmpty() || subLevel(level, s.subLevel().get()) != null)
                && level.isLoaded(BlockPos.of(s.pos())) && isStar(level, s)) {
            level.setBlock(BlockPos.of(s.pos()), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        player.setData(ModDataAttachments.ENGINE_STAR.get(), EngineStarSpot.NONE);
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        EngineStarSpot s = spot(player);
        if (!s.placed()) return;
        ServerLevel level = player.serverLevel();
        if (!level.dimension().equals(s.dimension())) { // went through a portal: the star stays behind, so goes
            remove(player);
            return;
        }
        BlockPos pos = BlockPos.of(s.pos());
        SubLevel sub = s.subLevel().isEmpty() ? null : subLevel(level, s.subLevel().get());
        if (s.subLevel().isPresent() && sub == null || !level.isLoaded(pos)) {
            // its carriage has gone, or it is out of loaded range: forget it (the block, if any is left,
            // clears itself when it next loads)
            player.setData(ModDataAttachments.ENGINE_STAR.get(), EngineStarSpot.NONE);
            return;
        }
        if (!isStar(level, s)) { // replaced by something else: nothing left to take away
            player.setData(ModDataAttachments.ENGINE_STAR.get(), EngineStarSpot.NONE);
            return;
        }
        if (EngineStarSpot.shouldRemove(s, distanceFromCell(player, sub, pos), worldDistance(player, sub, pos),
                PerkPoints.active(player))) {
            remove(player);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) safeRemove(player);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) safeRemove(player); // left by a crash
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) safeRemove(player);
    }

    private static void safeRemove(ServerPlayer player) {
        try {
            remove(player);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not remove {}'s Engine Star", player.getGameProfile().getName(), e);
            player.setData(ModDataAttachments.ENGINE_STAR.get(), EngineStarSpot.NONE);
        }
    }

    private static boolean isStar(ServerLevel level, EngineStarSpot s) {
        return level.getBlockState(BlockPos.of(s.pos())).is(ModBlocks.ENGINE_STAR.get());
    }

    /** The player's feet to the cell's bottom centre, in the carriage's frame when it has one. */
    private static double distanceFromCell(ServerPlayer player, SubLevel sub, BlockPos pos) {
        Vector3d feet = new Vector3d(player.getX(), player.getY(), player.getZ());
        if (sub != null) feet = sub.logicalPose().transformPositionInverse(feet);
        return feet.distance(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
    }

    /** The player's feet to the cell's bottom centre in the world, wherever the carriage has carried it. */
    private static double worldDistance(ServerPlayer player, SubLevel sub, BlockPos pos) {
        Vector3d cell = new Vector3d(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        if (sub != null) cell = sub.logicalPose().transformPosition(cell);
        return cell.distance(player.getX(), player.getY(), player.getZ());
    }

    /** Is a player's spot this star? For the block's own check that it still belongs to someone. */
    public static boolean ownsStar(ServerPlayer player, ServerLevel level, BlockPos pos) {
        return spot(player).isAt(level.dimension(), pos.asLong());
    }

    private static BlockPos cellOf(SubLevel frame, ServerPlayer player) {
        if (frame == null) return player.blockPosition();
        Vector3d local = frame.logicalPose().transformPositionInverse(
            new Vector3d(player.getX(), player.getY() + 0.01, player.getZ()));
        return BlockPos.containing(local.x, local.y, local.z);
    }

    private static SubLevel subLevel(ServerLevel level, UUID id) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return null;
        SubLevel sub = container.getSubLevel(id);
        return sub == null || sub.isRemoved() ? null : sub;
    }
}
