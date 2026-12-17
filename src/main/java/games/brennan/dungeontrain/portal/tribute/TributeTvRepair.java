package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.vista.TvBlocks;
import games.brennan.dungeontrain.editor.PortalRoomTemplateStore;
import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.mehvahdjukaar.vista.common.tv.TVBlock;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;

/**
 * Puts a tribute room's TV back the way the bundled template has it, when the room is stood for its
 * owner's death visit. A room saved after an explosion took TV blocks out (before {@code TributeRoomGuard}
 * spared them) kept a broken screen, re-merged by Vista into smaller ones; every visit stood it again.
 *
 * <p>Only the template's TV cells are touched: a cell that is not exactly the template's TV state
 * (gone, something else, or a TV re-merged into another screen; power aside) means every template
 * cell is rewritten with its state and block entity data, slot empty, so {@code TvBlocks.tuneTributeTvs} tunes it next. TVs the owner placed
 * elsewhere stay. Rooms are stamped unrotated at their origin, so template positions map one to one.</p>
 */
public final class TributeTvRepair {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Clients see the change; no neighbour updates, so Vista does not re-merge the screen mid-repair. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private TributeTvRepair() {}

    /** Repair the TV of the room stamped at {@code roomOrigin}; how many cells were rewritten (0 when intact). */
    public static int repair(ServerLevel level, BlockPos roomOrigin, CarriageDims dims, String owner) {
        Optional<StructureTemplate> template = PortalRoomTemplateStore.get(level, TributeRooms.TEMPLATE, dims);
        if (template.isEmpty()) return 0;
        List<StructureTemplate.StructureBlockInfo> cells = tvCells(template.get());
        long damaged = cells.stream().filter(c -> !sameTv(level.getBlockState(roomOrigin.offset(c.pos())), c.state())).count();
        if (damaged == 0) return 0;
        // All or nothing: the merged size lives in one cell's block entity, and that cell can look
        // intact while holding the size of whatever smaller screen the rest re-merged into.
        for (StructureTemplate.StructureBlockInfo cell : cells) restore(level, roomOrigin.offset(cell.pos()), cell);
        LOGGER.info("[DungeonTrain] tribute room: repaired {}'s TV ({} of {} block(s) were damaged)", owner, damaged, cells.size());
        return cells.size();
    }

    /** Same TV cell, power aside: a save holds the screen as it was left, on or off. */
    static boolean sameTv(BlockState have, BlockState want) {
        if (have.getBlock() != want.getBlock()) return false;
        if (!have.hasProperty(TVBlock.POWER_STATE) || !want.hasProperty(TVBlock.POWER_STATE)) return have.equals(want);
        return have.setValue(TVBlock.POWER_STATE, want.getValue(TVBlock.POWER_STATE)).equals(want);
    }

    /** Where the bundled template has its TV, counted from the room's origin; empty when it has none. */
    static List<BlockPos> templateTvs(ServerLevel level, CarriageDims dims) {
        return PortalRoomTemplateStore.get(level, TributeRooms.TEMPLATE, dims)
            .map(template -> tvCells(template).stream().map(StructureTemplate.StructureBlockInfo::pos).toList())
            .orElse(List.of());
    }

    private static List<StructureTemplate.StructureBlockInfo> tvCells(StructureTemplate template) {
        return template.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), tvBlock()).stream()
            .filter(info -> TvBlocks.isTelevision(info.state()))
            .toList();
    }

    private static Block tvBlock() {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(TvBlocks.TV_ID);
    }

    /** The template's state and block entity (or none, as the template has it) at {@code pos}, slot empty. */
    private static void restore(ServerLevel level, BlockPos pos, StructureTemplate.StructureBlockInfo cell) {
        BlockState want = cell.state();
        level.setBlock(pos, want, FLAGS);
        if (cell.nbt() == null) {
            if (level.getBlockEntity(pos) != null) level.removeBlockEntity(pos);
        } else {
            CompoundTag tag = cell.nbt().copy();
            tag.remove("Items"); // the slot is the tuner, filled by TvBlocks.tuneTributeTvs, never saved
            BlockEntity be = level.getBlockEntity(pos);
            try {
                if (be != null) {
                    be.loadWithComponents(tag, level.registryAccess());
                    be.setChanged();
                } else {
                    tag.putString("id", TvBlocks.TV_ID.toString());
                    BlockEntity made = BlockEntity.loadStatic(pos, want, tag, level.registryAccess());
                    if (made != null) level.setBlockEntity(made);
                }
            } catch (RuntimeException e) {
                LOGGER.warn("[DungeonTrain] tribute room: could not restore TV data at {}: {}", pos, e.toString());
            }
        }
        level.sendBlockUpdated(pos, want, want, Block.UPDATE_CLIENTS);
    }
}
