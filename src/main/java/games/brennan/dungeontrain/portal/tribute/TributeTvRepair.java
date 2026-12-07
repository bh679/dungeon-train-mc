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
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;

/**
 * Puts a tribute room's TV back the way the bundled template has it, when the room is stood for its
 * owner's death visit. A room saved after an explosion took TV blocks out (before {@code TributeRoomGuard}
 * spared them) kept a broken screen, re-merged by Vista into smaller ones; every visit stood it again.
 *
 * <p>Only the template's TV cells are touched: a cell that is not exactly the template's TV state
 * (gone, something else, or a TV re-merged into another screen) gets the template's state and its block
 * entity data, slot empty, so {@code TvBlocks.tuneTributeTvs} tunes it next. TVs the owner placed
 * elsewhere stay. Rooms are stamped unrotated at their origin, so template positions map one to one.</p>
 */
public final class TributeTvRepair {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Clients see the change; no neighbour updates, so Vista does not re-merge the screen mid-repair. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private TributeTvRepair() {}

    /** Repair the TV of the room stamped at {@code roomOrigin}; how many cells were put back. */
    public static int repair(ServerLevel level, BlockPos roomOrigin, CarriageDims dims, String owner) {
        Optional<StructureTemplate> template = PortalRoomTemplateStore.get(level, TributeRooms.TEMPLATE, dims);
        if (template.isEmpty()) return 0;
        List<StructureTemplate.StructureBlockInfo> cells = tvCells(template.get());
        int fixed = 0;
        for (StructureTemplate.StructureBlockInfo cell : cells) {
            if (restore(level, roomOrigin.offset(cell.pos()), cell)) fixed++;
        }
        if (fixed > 0) {
            LOGGER.info("[DungeonTrain] tribute room: repaired {} of {} TV block(s) in {}'s room", fixed, cells.size(), owner);
        }
        return fixed;
    }

    private static List<StructureTemplate.StructureBlockInfo> tvCells(StructureTemplate template) {
        return template.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), tvBlock()).stream()
            .filter(info -> TvBlocks.isTelevision(info.state()))
            .toList();
    }

    private static Block tvBlock() {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(TvBlocks.TV_ID);
    }

    /** Whether {@code pos} needed the template's TV put back, and got it. */
    private static boolean restore(ServerLevel level, BlockPos pos, StructureTemplate.StructureBlockInfo cell) {
        BlockState want = cell.state();
        if (level.getBlockState(pos).equals(want)) return false;
        level.setBlock(pos, want, FLAGS);
        BlockEntity be = level.getBlockEntity(pos);
        if (be != null && cell.nbt() != null) {
            CompoundTag tag = cell.nbt().copy();
            tag.remove("Items"); // the slot is the tuner, filled by TvBlocks.tuneTributeTvs, never saved
            try {
                be.loadWithComponents(tag, level.registryAccess());
            } catch (RuntimeException e) {
                LOGGER.warn("[DungeonTrain] tribute room: could not restore TV data at {}: {}", pos, e.toString());
            }
            be.setChanged();
        }
        level.sendBlockUpdated(pos, want, want, Block.UPDATE_CLIENTS);
        return true;
    }
}
