package games.brennan.dungeontrain.block.dungeonchest;

import com.mojang.datafixers.util.Pair;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.registry.ModMenuTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The Dungeon Chest screen's container: the chest's ten fixed slots ({@link DungeonChestSlots}) over the
 * player inventory, plus the three buttons, sent as vanilla menu-button clicks.
 *
 * <p>Server side the slots hold the player's own chest, read from {@link DungeonChestStore} when it opens
 * and staged back into it when it closes (also on logout and death, which close it) and after each button.
 * The store writes the staged chest to disk with the player's own save, so the two never disagree.</p>
 */
public class DungeonChestMenu extends AbstractContainerMenu {

    /** Button ids, sent by the screen through {@code handleInventoryButtonClick}. */
    public static final int BUTTON_TAKE_ALL = 0, BUTTON_STORE_ALL = 1, BUTTON_SWAP = 2;

    /** Layout on the screen texture. */
    public static final int ROW_X = 8, ROW_Y = 18, KEY_X = 8, KEY_Y = 52;
    public static final int INVENTORY_Y = 97, HOTBAR_Y = 155, IMAGE_HEIGHT = 180;

    private static final int CHEST_SLOTS = DungeonChestSlots.SIZE;
    private static final int PLAYER_SLOTS = 36;

    /** The empty-slot outlines, all in the block atlas: vanilla's armour and smithing-table ones. */
    private static final List<ResourceLocation> EMPTY_ICONS = List.of(
        InventoryMenu.EMPTY_ARMOR_SLOT_HELMET,
        InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE,
        InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS,
        InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS,
        ResourceLocation.withDefaultNamespace("item/empty_slot_sword"),
        InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD,
        ResourceLocation.withDefaultNamespace("item/empty_slot_pickaxe"),
        ResourceLocation.withDefaultNamespace("item/empty_slot_shovel"),
        ResourceLocation.withDefaultNamespace("item/empty_slot_hoe"));

    private final Container chest;
    private final DungeonChestBlockEntity blockEntity;
    private final String profile;
    /** What the store holds for this chest now: what it opened with, or the last button's result. */
    private List<ItemStack> lastSaved;

    /** Client side: a stand-in container the slot sync fills. */
    public static DungeonChestMenu client(int id, Inventory inventory) {
        return new DungeonChestMenu(id, inventory, new SimpleContainer(CHEST_SLOTS), null, null);
    }

    /** Server side: {@code player}'s chest on {@code profile}, opened at {@code blockEntity}. */
    static DungeonChestMenu server(int id, Inventory inventory, DungeonChestBlockEntity blockEntity, String profile) {
        Player player = inventory.player;
        SimpleContainer chest = new SimpleContainer(CHEST_SLOTS);
        List<ItemStack> kept = DungeonChestStore.DEFAULT.load(player.getUUID(), profile, player.registryAccess());
        for (int i = 0; i < CHEST_SLOTS; i++) chest.setItem(i, kept.get(i));
        return new DungeonChestMenu(id, inventory, chest, blockEntity, profile);
    }

    private DungeonChestMenu(int id, Inventory inventory, Container chest, DungeonChestBlockEntity blockEntity,
                             String profile) {
        super(ModMenuTypes.DUNGEON_CHEST.get(), id);
        checkContainerSize(chest, CHEST_SLOTS);
        this.chest = chest;
        this.blockEntity = blockEntity;
        this.profile = profile;
        this.lastSaved = contents(chest);
        if (blockEntity != null) blockEntity.startOpen(inventory.player);
        for (int i = 0; i < DungeonChestSlots.KEY_SLOT; i++) {
            addSlot(new ChestSlot(chest, i, ROW_X + i * 18, ROW_Y));
        }
        addSlot(new ChestSlot(chest, DungeonChestSlots.KEY_SLOT, KEY_X, KEY_Y));
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, INVENTORY_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col, 8 + col * 18, HOTBAR_Y));
    }

    /** Whether this menu was opened at {@code chest}: its opener count. */
    boolean isFor(DungeonChestBlockEntity chest) {
        return blockEntity == chest;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack before = stack.copy();
        if (index < CHEST_SLOTS) {
            if (!moveItemStackTo(stack, CHEST_SLOTS, CHEST_SLOTS + PLAYER_SLOTS, true)) return ItemStack.EMPTY;
        } else if (!moveIntoChest(stack)) {
            return ItemStack.EMPTY;
        }
        // Nothing moved: say so, or vanilla's quick-move loop calls us again forever.
        if (stack.getCount() == before.getCount()) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return before;
    }

    /** Shift-click from the inventory: into the first chest slot that takes it. */
    private boolean moveIntoChest(ItemStack stack) {
        boolean moved = false;
        for (int i = 0; i < CHEST_SLOTS && !stack.isEmpty(); i++) {
            if (DungeonChestSlots.accepts(i, stack) && moveItemStackTo(stack, i, i + 1, false)) moved = true;
        }
        return moved;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!(player instanceof ServerPlayer serverPlayer) || profile == null) return false;
        if (!getCarried().isEmpty()) return false;
        Inventory inventory = player.getInventory();
        List<ItemStack> worn = new ArrayList<>(4);
        for (int i = 0; i < DungeonChestSlots.ARMOUR_COUNT; i++) {
            worn.add(player.getItemBySlot(DungeonChestSlots.equipmentSlot(i)));
        }
        List<ItemStack> main = new ArrayList<>(PLAYER_SLOTS);
        for (int i = 0; i < PLAYER_SLOTS; i++) main.add(inventory.getItem(i));
        DungeonChestMoves.Result result = switch (id) {
            case BUTTON_TAKE_ALL -> DungeonChestMoves.takeAll(contents(chest), worn, main);
            case BUTTON_STORE_ALL -> DungeonChestMoves.storeAll(contents(chest), worn, main);
            case BUTTON_SWAP -> DungeonChestMoves.swap(contents(chest), worn, main);
            default -> null;
        };
        if (result == null) return false;
        for (int i = 0; i < CHEST_SLOTS; i++) chest.setItem(i, result.chest().get(i));
        for (int i = 0; i < DungeonChestSlots.ARMOUR_COUNT; i++) {
            player.setItemSlot(DungeonChestSlots.equipmentSlot(i), result.worn().get(i));
        }
        for (int i = 0; i < PLAYER_SLOTS; i++) inventory.setItem(i, result.main().get(i));
        save(serverPlayer);
        broadcastChanges();
        return true;
    }

    @Override
    public boolean stillValid(Player player) {
        if (!player.isAlive()) return false;
        return blockEntity == null || Container.stillValidBlockEntity(blockEntity, player);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (player instanceof ServerPlayer serverPlayer && profile != null) {
            if (!sameStacks(lastSaved, contents(chest))) save(serverPlayer);
            // Closed by logout, after the logout save: the inventory already left these items out.
            if (serverPlayer.hasDisconnected()) DungeonChestStore.DEFAULT.flush(serverPlayer.getUUID());
            if (blockEntity != null) blockEntity.stopOpen(player);
        }
    }

    /** Stages the chest in the store; it reaches disk with the player's next save. */
    private void save(ServerPlayer player) {
        lastSaved = contents(chest);
        DungeonChestStore.DEFAULT.stage(player.getUUID(), profile, lastSaved, player.registryAccess());
    }

    private static List<ItemStack> contents(Container container) {
        List<ItemStack> out = new ArrayList<>(container.getContainerSize());
        for (int i = 0; i < container.getContainerSize(); i++) out.add(container.getItem(i).copy());
        return out;
    }

    private static boolean sameStacks(List<ItemStack> a, List<ItemStack> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            if (!ItemStack.matches(a.get(i), b.get(i))) return false;
        }
        return true;
    }

    /** A chest slot: takes only what {@link DungeonChestSlots} lets it, and shows its outline when empty. */
    private static final class ChestSlot extends Slot {
        private final int chestIndex;

        ChestSlot(Container container, int index, int x, int y) {
            super(container, index, x, y);
            this.chestIndex = index;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return DungeonChestSlots.accepts(chestIndex, stack);
        }

        @Override
        public int getMaxStackSize() {
            return chestIndex < DungeonChestSlots.ARMOUR_COUNT ? 1 : super.getMaxStackSize();
        }

        @Override
        public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
            if (chestIndex >= EMPTY_ICONS.size()) return null;
            return Pair.of(InventoryMenu.BLOCK_ATLAS, EMPTY_ICONS.get(chestIndex));
        }
    }
}
