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
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The Dungeon Chest screen's container: the chest's twelve fixed slots ({@link DungeonChestSlots}) and its
 * emerald count ({@link DungeonChestEmeralds}) over the player inventory. Swap and the emerald slot's clicks
 * are sent as vanilla menu-button clicks.
 *
 * <p>Server side the slots hold the player's own chest, read from {@link DungeonChestStore} when it opens
 * and staged back into it when it closes (also on logout and death, which close it) and after each click.
 * The store writes the staged chest to disk with the player's own save, so the two never disagree.</p>
 */
public class DungeonChestMenu extends AbstractContainerMenu {

    /** Button ids, sent by the screen through {@code handleInventoryButtonClick}. */
    public static final int BUTTON_SWAP = 2;
    /** The emerald slot's clicks: one onto the cursor, a stack or all that fit into the inventory, bank the cursor. */
    public static final int EMERALD_TAKE_ONE = 3, EMERALD_TAKE_STACK = 4, EMERALD_TAKE_ALL = 5, EMERALD_DEPOSIT = 6;

    /** Layout on the screen texture. */
    public static final int ROW_X = 8, ROW_Y = 18, KEY_X = 8, KEY_Y = 40, EMERALD_X = 70, EMERALD_Y = 40;
    public static final int INVENTORY_Y = 72, HOTBAR_Y = 130, IMAGE_HEIGHT = 155;

    /** The emerald count travels as three 16-bit data slots: vanilla sends each as a short. */
    private static final int COUNT_PARTS = 3;

    private static final int CHEST_SLOTS = DungeonChestSlots.SIZE;
    private static final int PLAYER_SLOTS = 36;

    /**
     * The empty-slot outlines, all in the block atlas: vanilla's armour and smithing-table ones, then the
     * keys' own in the same style ({@code scripts/dungeon-chest/build-slot-icons.py}).
     */
    private static final List<ResourceLocation> EMPTY_ICONS = List.of(
        InventoryMenu.EMPTY_ARMOR_SLOT_HELMET,
        InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE,
        InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS,
        InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS,
        ResourceLocation.withDefaultNamespace("item/empty_slot_sword"),
        ResourceLocation.withDefaultNamespace("item/empty_slot_sword"),
        ResourceLocation.withDefaultNamespace("item/empty_slot_pickaxe"),
        ResourceLocation.withDefaultNamespace("item/empty_slot_shovel"),
        ResourceLocation.withDefaultNamespace("item/empty_slot_hoe"),
        emptyIcon("empty_slot_trial_key"),
        emptyIcon("empty_slot_ominous_trial_key"),
        emptyIcon("empty_slot_dungeon_trial_key"));

    /** The emerald slot's outline when nothing is banked, drawn by the screen. */
    public static final ResourceLocation EMPTY_EMERALD_ICON = emptyIcon("empty_slot_emerald");

    private static ResourceLocation emptyIcon(String name) {
        return ResourceLocation.fromNamespaceAndPath(games.brennan.dungeontrain.DungeonTrain.MOD_ID, "item/" + name);
    }

    private final Container chest;
    private final DungeonChestBlockEntity blockEntity;
    private final String profile;
    /** What the store holds for this chest now: what it opened with, or the last button's result. */
    private List<ItemStack> lastSaved;
    /** Server side: the banked emeralds. */
    private long emeralds;
    private long lastSavedEmeralds;
    /** Client side: the banked emeralds as the server last sent them. */
    private final ContainerData emeraldData;

    /** Client side: a stand-in container the slot sync fills. */
    public static DungeonChestMenu client(int id, Inventory inventory) {
        return new DungeonChestMenu(id, inventory, new SimpleContainer(CHEST_SLOTS), 0, null, null);
    }

    /** Server side: {@code player}'s chest on {@code profile}, opened at {@code blockEntity}. */
    static DungeonChestMenu server(int id, Inventory inventory, DungeonChestBlockEntity blockEntity, String profile) {
        Player player = inventory.player;
        SimpleContainer chest = new SimpleContainer(CHEST_SLOTS);
        DungeonChestStore.Chest kept = DungeonChestStore.DEFAULT.load(player.getUUID(), profile, player.registryAccess());
        for (int i = 0; i < CHEST_SLOTS; i++) chest.setItem(i, kept.items().get(i));
        return new DungeonChestMenu(id, inventory, chest, kept.emeralds(), blockEntity, profile);
    }

    private DungeonChestMenu(int id, Inventory inventory, Container chest, long emeralds,
                             DungeonChestBlockEntity blockEntity, String profile) {
        super(ModMenuTypes.DUNGEON_CHEST.get(), id);
        checkContainerSize(chest, CHEST_SLOTS);
        this.chest = chest;
        this.blockEntity = blockEntity;
        this.profile = profile;
        this.lastSaved = contents(chest);
        this.emeralds = emeralds;
        this.lastSavedEmeralds = emeralds;
        this.emeraldData = profile == null ? new SimpleContainerData(COUNT_PARTS) : serverCount();
        if (blockEntity != null) blockEntity.startOpen(inventory.player);
        for (int i = 0; i < DungeonChestSlots.FIRST_KEY_SLOT; i++) {
            addSlot(new ChestSlot(chest, i, ROW_X + i * 18, ROW_Y));
        }
        for (int i = DungeonChestSlots.FIRST_KEY_SLOT; i < CHEST_SLOTS; i++) {
            addSlot(new ChestSlot(chest, i, KEY_X + (i - DungeonChestSlots.FIRST_KEY_SLOT) * 18, KEY_Y));
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, INVENTORY_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) addSlot(new Slot(inventory, col, 8 + col * 18, HOTBAR_Y));
        addDataSlots(emeraldData);
    }

    /** The server's count, read 16 bits at a time for the data-slot sync. */
    private ContainerData serverCount() {
        return new ContainerData() {
            @Override public int get(int index) { return (int) ((emeralds >>> (16 * index)) & 0xFFFF); }
            @Override public void set(int index, int value) {}
            @Override public int getCount() { return COUNT_PARTS; }
        };
    }

    /** The banked emeralds: the server's own count, or on the client the last one it sent. */
    public long emeralds() {
        if (profile != null) return emeralds;
        long count = 0;
        for (int i = 0; i < COUNT_PARTS; i++) count |= (long) (emeraldData.get(i) & 0xFFFF) << (16 * i);
        return count;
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
        } else if (DungeonChestEmeralds.banks(stack)) {
            // Shift-clicked emeralds go to the bank, whole. The client waits for the server's count.
            if (profile == null) return ItemStack.EMPTY;
            emeralds += stack.getCount();
            slot.setByPlayer(ItemStack.EMPTY);
            if (player instanceof ServerPlayer serverPlayer) save(serverPlayer);
            return ItemStack.EMPTY;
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
        boolean done = id == BUTTON_SWAP ? swap(player) : emeraldClick(player, id);
        if (!done) return false;
        save(serverPlayer);
        broadcastChanges();
        return true;
    }

    /** The emerald slot's clicks: banks the cursor, or takes emeralds out onto it or into the inventory. */
    private boolean emeraldClick(Player player, int id) {
        Inventory inventory = player.getInventory();
        List<ItemStack> main = new ArrayList<>(PLAYER_SLOTS);
        for (int i = 0; i < PLAYER_SLOTS; i++) main.add(inventory.getItem(i));
        DungeonChestEmeralds.Result result = switch (id) {
            case EMERALD_DEPOSIT -> DungeonChestEmeralds.deposit(emeralds, getCarried(), main);
            case EMERALD_TAKE_ONE -> DungeonChestEmeralds.takeOne(emeralds, getCarried(), main);
            case EMERALD_TAKE_STACK -> DungeonChestEmeralds.takeStacks(emeralds, 1, getCarried(), main);
            case EMERALD_TAKE_ALL -> DungeonChestEmeralds.takeAll(emeralds, getCarried(), main);
            default -> null;
        };
        if (result == null || result.bank() == emeralds) return false;
        emeralds = result.bank();
        setCarried(result.carried());
        for (int i = 0; i < PLAYER_SLOTS; i++) inventory.setItem(i, result.main().get(i));
        return true;
    }

    /** Swap: worn armour and hotbar gear trade places with the chest's ({@link DungeonChestMoves#swap}). */
    private boolean swap(Player player) {
        if (!getCarried().isEmpty()) return false;
        Inventory inventory = player.getInventory();
        List<ItemStack> worn = new ArrayList<>(4);
        for (int i = 0; i < DungeonChestSlots.ARMOUR_COUNT; i++) {
            worn.add(player.getItemBySlot(DungeonChestSlots.equipmentSlot(i)));
        }
        List<ItemStack> main = new ArrayList<>(PLAYER_SLOTS);
        for (int i = 0; i < PLAYER_SLOTS; i++) main.add(inventory.getItem(i));
        DungeonChestMoves.Result result = DungeonChestMoves.swap(contents(chest), worn, main);
        for (int i = 0; i < CHEST_SLOTS; i++) chest.setItem(i, result.chest().get(i));
        for (int i = 0; i < DungeonChestSlots.ARMOUR_COUNT; i++) {
            player.setItemSlot(DungeonChestSlots.equipmentSlot(i), result.worn().get(i));
        }
        for (int i = 0; i < PLAYER_SLOTS; i++) inventory.setItem(i, result.main().get(i));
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
            if (emeralds != lastSavedEmeralds || !sameStacks(lastSaved, contents(chest))) save(serverPlayer);
            // Closed by logout, after the logout save: the inventory already left these items out.
            if (serverPlayer.hasDisconnected()) DungeonChestStore.DEFAULT.flush(serverPlayer.getUUID());
            if (blockEntity != null) blockEntity.stopOpen(player);
        }
    }

    /** Stages the chest in the store; it reaches disk with the player's next save. */
    private void save(ServerPlayer player) {
        lastSaved = contents(chest);
        lastSavedEmeralds = emeralds;
        DungeonChestStore.DEFAULT.stage(player.getUUID(), profile,
            new DungeonChestStore.Chest(lastSaved, emeralds), player.registryAccess());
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
