package games.brennan.dungeontrain.world;

import games.brennan.dungeontrain.mixin.CompoundContainerAccessor;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.HashSet;
import java.util.Set;

/**
 * Which blocks a screen changes, read off the screen itself.
 *
 * @param known      the blocks its slots are in
 * @param maybeOther whether it may change a block its slots don't name: a slot in something else (a machine's own
 *                   container), or no slot but the player's own (buttons). The last block clicked stands in for it.
 */
record ScreenBlocks(Set<GlobalPos> known, boolean maybeOther) {

    /** A screen that changes no block. */
    static final ScreenBlocks NONE = new ScreenBlocks(Set.of(), false);

    ScreenBlocks {
        known = Set.copyOf(known);
    }

    static ScreenBlocks of(AbstractContainerMenu menu) {
        Set<GlobalPos> known = new HashSet<>();
        boolean maybeOther = false;
        for (Slot slot : menu.slots) {
            if (!(slot.container instanceof Inventory)) maybeOther |= !addBlocks(slot.container, known);
        }
        return new ScreenBlocks(known, maybeOther || known.isEmpty());
    }

    /** Adds the blocks {@code container} is; false when it is, or partly is, something else. */
    private static boolean addBlocks(Container container, Set<GlobalPos> out) {
        if (container instanceof CompoundContainer pair) {
            CompoundContainerAccessor halves = (CompoundContainerAccessor) pair;
            boolean first = addBlocks(halves.dungeontrain$first(), out);
            return addBlocks(halves.dungeontrain$second(), out) && first;
        }
        if (!(container instanceof BlockEntity block) || block.getLevel() == null) return false;
        out.add(GlobalPos.of(block.getLevel().dimension(), block.getBlockPos().immutable()));
        return true;
    }
}
