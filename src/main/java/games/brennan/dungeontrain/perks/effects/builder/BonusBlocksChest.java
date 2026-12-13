package games.brennan.dungeontrain.perks.effects.builder;

import games.brennan.dungeontrain.train.CarriageDoorCells;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The one Bonus Blocks chest a drifting carriage gets: finding it, setting it down by the entrance
 * door, and adding a share to it. The chest's block entity carries {@link #TAG} in its NeoForge
 * persistent data, which is how the relay capture, container parking and Drift Gift tell it apart
 * from a chest the carriage's builder put there.
 */
public final class BonusBlocksChest {

    /** Persistent-data flag on a Bonus Blocks chest's block entity. */
    public static final String TAG = "dungeontrain:bonus_blocks";
    /** NeoForge's key for a block entity's persistent data in its saved tag. */
    private static final String NEOFORGE_DATA = "NeoForgeData";
    /** Lang key of the chest's name. */
    public static final String NAME_KEY = "block.dungeontrain.bonus_blocks_chest";
    /** How far from the doorway the chest may go, in blocks. */
    private static final int REACH = 4;
    private static final int[][] AROUND = aroundOffsets(REACH);

    private BonusBlocksChest() {}

    /** Whether {@code be} is a Bonus Blocks chest. */
    public static boolean isBonusChest(@Nullable BlockEntity be) {
        return be instanceof ChestBlockEntity && be.getPersistentData().getBoolean(TAG);
    }

    /** Whether a saved block-entity tag is a Bonus Blocks chest's. */
    public static boolean isBonusChestTag(@Nullable CompoundTag beTag) {
        return beTag != null && beTag.getCompound(NEOFORGE_DATA).getBoolean(TAG);
    }

    /** The carriage's Bonus Blocks chest, or null when it has none yet. */
    @Nullable
    public static ChestBlockEntity find(ServerLevel level, SharedCarriageRegistry.Instance inst) {
        BlockPos origin = inst.shipyardOrigin;
        for (int dx = 0; dx < inst.dims.length(); dx++) {
            for (int dy = 0; dy < inst.dims.height(); dy++) {
                for (int dz = 0; dz < inst.dims.width(); dz++) {
                    BlockEntity be = level.getBlockEntity(origin.offset(dx, dy, dz));
                    if (isBonusChest(be)) return (ChestBlockEntity) be;
                }
            }
        }
        return null;
    }

    /** Set a fresh chest down by the entrance door; null when there is no free floor near either door. */
    @Nullable
    public static ChestBlockEntity place(ServerLevel level, SharedCarriageRegistry.Instance inst) {
        BlockPos spot = spot(level, inst);
        if (spot == null) return null;
        ChestBlockEntity[] out = new ChestBlockEntity[1];
        BonusBlocksContext.run(() -> {
            BlockState chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.WEST);
            if (!level.setBlock(spot, chest, 3)) return;
            if (!(level.getBlockEntity(spot) instanceof ChestBlockEntity be)) return;
            be.getPersistentData().putBoolean(TAG, true);
            be.applyComponents(DataComponentMap.builder()
                .set(DataComponents.CUSTOM_NAME, Component.translatable(NAME_KEY))
                .build(), DataComponentPatch.EMPTY);
            be.setChanged();
            out[0] = be;
        });
        return out[0];
    }

    /** Put {@code stacks} in the chest, topping up matching stacks first; what does not fit is dropped. */
    public static int add(ChestBlockEntity chest, List<ItemStack> stacks) {
        int added = 0;
        for (ItemStack stack : stacks) {
            ItemStack left = stack.copy();
            for (int slot = 0; slot < chest.getContainerSize() && !left.isEmpty(); slot++) {
                ItemStack here = chest.getItem(slot);
                if (here.isEmpty() || !ItemStack.isSameItemSameComponents(here, left)) continue;
                int move = Math.min(left.getCount(), here.getMaxStackSize() - here.getCount());
                if (move <= 0) continue;
                chest.setItem(slot, here.copyWithCount(here.getCount() + move));
                left.shrink(move);
            }
            for (int slot = 0; slot < chest.getContainerSize() && !left.isEmpty(); slot++) {
                if (!chest.getItem(slot).isEmpty()) continue;
                chest.setItem(slot, left.copy());
                left.setCount(0);
            }
            added += stack.getCount() - left.getCount();
        }
        chest.setChanged();
        return added;
    }

    /** First free floor cell near the entrance door, then the far door; inside the box, off the doorway's line. */
    @Nullable
    private static BlockPos spot(ServerLevel level, SharedCarriageRegistry.Instance inst) {
        List<BlockPos> doors = CarriageDoorCells.doorBases(inst.shipyardOrigin, inst.dims);
        BlockPos origin = inst.shipyardOrigin;
        for (int i = 0; i < doors.size(); i++) {
            BlockPos door = doors.get(i);
            int inward = i == 0 ? 1 : -1;
            BlockPos start = door.offset(inward, 0, 0);
            for (int[] o : AROUND) {
                BlockPos at = start.offset(o[0], 0, o[1]);
                if (!insideWalls(at, origin, inst)) continue;
                if (at.getZ() == door.getZ() && Math.abs(at.getX() - door.getX()) <= 1) continue; // keep the doorway clear
                if (fits(level, at) && fits(level, at.above())
                        && level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)) {
                    return at;
                }
            }
        }
        return null;
    }

    private static boolean insideWalls(BlockPos at, BlockPos origin, SharedCarriageRegistry.Instance inst) {
        int dx = at.getX() - origin.getX();
        int dz = at.getZ() - origin.getZ();
        return dx > 0 && dx < inst.dims.length() - 1 && dz > 0 && dz < inst.dims.width() - 1;
    }

    private static boolean fits(ServerLevel level, BlockPos cell) {
        BlockState state = level.getBlockState(cell);
        return state.isAir() && state.getFluidState().isEmpty();
    }

    /** Offsets nearest first, the spot itself included. */
    static int[][] aroundOffsets(int reach) {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) out.add(new int[] {dx, dz});
        }
        out.sort(java.util.Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
        return out.toArray(new int[0][]);
    }
}
