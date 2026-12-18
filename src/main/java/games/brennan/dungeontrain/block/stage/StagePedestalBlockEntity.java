package games.brennan.dungeontrain.block.stage;

import games.brennan.dungeontrain.editor.ContainerContentsRoller;
import games.brennan.dungeontrain.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * The Stage Pedestal's one item, saved under the same {@code active_item} key a BetterEnd pedestal reads,
 * so the tag means the same thing once the placeholder is swapped for the real pedestal. It also keeps the
 * linked pool's items ({@link ContainerContentsRoller#NBT_PEDESTAL_PREVIEW}) and sends both to clients, so the
 * editor can cycle the pool's loot on top of it.
 */
public class StagePedestalBlockEntity extends BlockEntity implements Container {

    private ItemStack item = ItemStack.EMPTY;
    private List<Item> preview = List.of();

    public StagePedestalBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.STAGE_PEDESTAL.get(), pos, state);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        item = tag.contains(ContainerContentsRoller.NBT_PEDESTAL_ITEM, Tag.TAG_COMPOUND)
            ? ItemStack.parseOptional(registries, tag.getCompound(ContainerContentsRoller.NBT_PEDESTAL_ITEM))
            : ItemStack.EMPTY;
        List<Item> items = new ArrayList<>();
        ListTag ids = tag.getList(ContainerContentsRoller.NBT_PEDESTAL_PREVIEW, Tag.TAG_STRING);
        for (int i = 0; i < ids.size(); i++) {
            ResourceLocation id = ResourceLocation.tryParse(ids.getString(i));
            Item it = id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id);
            if (it != Items.AIR) items.add(it);
        }
        preview = List.copyOf(items);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!item.isEmpty()) tag.put(ContainerContentsRoller.NBT_PEDESTAL_ITEM, item.save(registries));
        if (!preview.isEmpty()) {
            ListTag ids = new ListTag();
            for (Item it : preview) ids.add(net.minecraft.nbt.StringTag.valueOf(BuiltInRegistries.ITEM.getKey(it).toString()));
            tag.put(ContainerContentsRoller.NBT_PEDESTAL_PREVIEW, ids);
        }
    }

    /** Every item the linked pool can roll, in pool order; empty when no pool is linked. */
    public List<Item> preview() {
        return preview;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** Saving also tells clients, so a re-roll or a taken item shows on top straight away. */
    @Override
    public void setChanged() {
        super.setChanged();
        if (level != null && !level.isClientSide) {
            BlockState state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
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
