package games.brennan.dungeontrain.block.stage;

import games.brennan.dungeontrain.editor.ContainerContentsRoller;
import games.brennan.dungeontrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The Stage Pedestal's one item, saved under the same {@code active_item} key a BetterEnd pedestal reads,
 * so the tag means the same thing once the placeholder is swapped for the real pedestal.
 */
public class StagePedestalBlockEntity extends BlockEntity implements Container {

    private ItemStack item = ItemStack.EMPTY;

    public StagePedestalBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.STAGE_PEDESTAL.get(), pos, state);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        item = tag.contains(ContainerContentsRoller.NBT_PEDESTAL_ITEM, Tag.TAG_COMPOUND)
            ? ItemStack.parseOptional(registries, tag.getCompound(ContainerContentsRoller.NBT_PEDESTAL_ITEM))
            : ItemStack.EMPTY;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!item.isEmpty()) tag.put(ContainerContentsRoller.NBT_PEDESTAL_ITEM, item.save(registries));
    }

    @Override
    public int getContainerSize() {
        return 1;
    }

    @Override
    public boolean isEmpty() {
        return item.isEmpty();
    }

    @Override
    public ItemStack getItem(int slot) {
        return slot == 0 ? item : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (slot != 0 || item.isEmpty()) return ItemStack.EMPTY;
        ItemStack out = item.split(amount);
        setChanged();
        return out;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (slot != 0) return ItemStack.EMPTY;
        ItemStack out = item;
        item = ItemStack.EMPTY;
        return out;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (slot != 0) return;
        item = stack.isEmpty() ? ItemStack.EMPTY : stack.split(1);
        setChanged();
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }

    @Override
    public boolean stillValid(Player player) {
        return Container.stillValidBlockEntity(this, player);
    }

    @Override
    public void clearContent() {
        item = ItemStack.EMPTY;
        setChanged();
    }
}
