package games.brennan.dungeontrain.block.dungeonchest;

import com.mojang.datafixers.util.Pair;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.registry.ModMenuTypes;
import games.brennan.ediblebackpacks.menu.BackpackSlotAppender;
import games.brennan.ediblebackpacks.mixin.AbstractContainerMenuAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * The Dungeon Chest screen's container: the chest's thirteen fixed slots ({@link DungeonChestSlots}) and its
 * emerald count ({@link DungeonChestEmeralds}) over the player inventory. The emerald count is a slot like
 * any other ({@link EmeraldSlot}), whose stack is the whole bank: it takes any number of emeralds, and a
 * take of more than a stack comes out as diamond blocks. Edible Backpacks' slots come last, as on an ordinary
 * chest; it draws their panels on any menu that has them.
 *
 * <p>Server side the slots hold the player's own chest, read from {@link DungeonChestStore} when it opens
 * and staged back into it when it closes (also on logout and death, which close it) and whenever the player
 * is saved with it open. {@link DungeonChestCommit} writes it to disk together with the player's own save.</p>
 */
public class DungeonChestMenu extends AbstractContainerMenu {

    /** Layout on the screen texture. */
    public static final int ROW_X = 8, ROW_Y = 18, KEY_X = 8, KEY_Y = 40, EMERALD_X = 88, EMERALD_Y = 40;
    public static final int INVENTORY_Y = 72, HOTBAR_Y = 130, IMAGE_HEIGHT = 155;

    /** The emerald count travels as three 16-bit data slots: vanilla sends each as a short. */
    private static final int COUNT_PARTS = 3;

    private static final int CHEST_SLOTS = DungeonChestSlots.SIZE;
    public static final int EMERALD_SLOT = DungeonChestQuickMove.EMERALD;
    /** The most the emerald slot's stack shows; past it the count is still banked, just not all in one stack. */
    private static final int SHOWN_CAP = 1_000_000_000;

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

    /** The emerald slot's outline when nothing is banked. */
    public static final ResourceLocation EMPTY_EMERALD_ICON = emptyIcon("empty_slot_emerald");

    private static ResourceLocation emptyIcon(String name) {
        return ResourceLocation.fromNamespaceAndPath(games.brennan.dungeontrain.DungeonTrain.MOD_ID, "item/" + name);
    }

    private final Container chest;
    private final DungeonChestBlockEntity blockEntity;
    private final String profile;
    /** What the store holds for this chest now: what it opened with, or what was last staged. */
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
        DungeonChestMenu menu = new DungeonChestMenu(id, inventory, chest, kept.emeralds(), blockEntity, profile);
        if (!kept.spill().isEmpty() && player instanceof ServerPlayer sp) {
            // What the retired Tribute Key slot held that the Trial Key slot couldn't take: to the player,
            // and the chest saved without it.
            for (ItemStack stack : kept.spill()) inventory.placeItemBackInInventory(stack.copy());
            menu.stage(sp, menu.lastSaved, menu.emeralds);
        }
        return menu;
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
        addSlot(new EmeraldSlot(this));
        BackpackSlotAppender.append((AbstractContainerMenuAccessor) this, inventory.player);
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

    /** Sets the bank: the server's own count, or on the client its copy until the server's next sync. */
    private void setEmeralds(long count) {
        long value = Math.max(0, count);
        if (profile != null) {
            emeralds = value;
            return;
        }
        for (int i = 0; i < COUNT_PARTS; i++) emeraldData.set(i, (int) ((value >>> (16 * i)) & 0xFFFF));
    }

    /** The bank as one stack of emeralds, as far as a stack can count. */
    private ItemStack shownEmeralds() {
        long count = emeralds();
        return count <= 0 ? ItemStack.EMPTY : new ItemStack(Items.EMERALD, (int) Math.min(count, SHOWN_CAP));
    }

    /** Whether {@code slot} is the emerald slot. */
    public static boolean isEmeraldSlot(Slot slot) {
        return slot instanceof EmeraldSlot;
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
        if (index == EMERALD_SLOT) {
            quickMoveEmeralds();
            // Always empty: one stack per shift-click, or vanilla's quick-move loop would empty the bank.
            return ItemStack.EMPTY;
        }
        if (DungeonChestQuickMove.depositsFirst(index)) {
            if (DungeonChestEmeralds.banks(stack)) {
                // Shift-clicked emeralds go to the bank, whole.
                setEmeralds(emeralds() + stack.getCount());
                slot.setByPlayer(ItemStack.EMPTY);
                return ItemStack.EMPTY;
            }
            moveIntoChest(stack);
        }
        moveOutOf(index, stack);
        // Nothing moved: say so, or vanilla's quick-move loop calls us again forever.
        if (stack.getCount() == before.getCount()) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return before;
    }

    /** Shift-click from the inventory or backpack: into the first chest slot that takes it. */
    private void moveIntoChest(ItemStack stack) {
        for (int i = 0; i < CHEST_SLOTS && !stack.isEmpty(); i++) {
            if (DungeonChestSlots.accepts(i, stack)) moveItemStackTo(stack, i, i + 1, false);
        }
    }

    /** What is left of {@code stack}, from slot {@code index}: into the player's inventory or backpack. */
    private void moveOutOf(int index, ItemStack stack) {
        for (DungeonChestQuickMove.Range to : DungeonChestQuickMove.ranges(index, slots.size())) {
            if (!stack.isEmpty()) moveItemStackTo(stack, to.start(), to.end(), to.reverse());
        }
    }

    /** Shift-click on the emerald slot: up to a stack of emeralds to the player, as far as there is room. */
    private void quickMoveEmeralds() {
        long bank = emeralds();
        if (bank <= 0) return;
        ItemStack moving = new ItemStack(Items.EMERALD, (int) Math.min(DungeonChestEmeralds.STACK, bank));
        int before = moving.getCount();
        moveOutOf(EMERALD_SLOT, moving);
        setEmeralds(bank - (before - moving.getCount()));
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        // Closed on the next tick (stillValid): this chest belongs to the run as it was.
        if (!sameProfile(player)) return;
        if (slotId == EMERALD_SLOT && clickType == ClickType.SWAP) {
            swapEmeralds(player.getInventory(), button);
        } else if (slotId == EMERALD_SLOT && clickType == ClickType.PICKUP && !getCarried().isEmpty()) {
            depositCarried(button);
        } else {
            super.clicked(slotId, button, clickType, player);
        }
    }

    /** Whether {@code player}'s run still opens the chest this menu was opened on. Always true on the client. */
    private boolean sameProfile(Player player) {
        return profile == null || !(player instanceof ServerPlayer serverPlayer)
            || profile.equals(DungeonChestStore.profileKey(serverPlayer));
    }

    /**
     * Something held clicked onto the emerald slot: emeralds bank, all of them on a left click, one on a right
     * click, however many are banked; anything else does nothing. (Vanilla would swap an emerald with other
     * components, a renamed one, for the bank's whole stack.)
     */
    private void depositCarried(int button) {
        ItemStack carried = getCarried();
        if (!DungeonChestEmeralds.banks(carried) || (button != 0 && button != 1)) return;
        int amount = button == 0 ? carried.getCount() : 1;
        setEmeralds(emeralds() + amount);
        setCarried(carried.copyWithCount(carried.getCount() - amount));
    }

    /**
     * A number key over the emerald slot: emeralds in that hotbar slot are banked; an empty hotbar slot gets
     * a take of the whole bank, as a click would. (Vanilla's swap would hand over the bank's stack as it is.)
     */
    private void swapEmeralds(Inventory inventory, int button) {
        if (!(button >= 0 && button < 9 || button == Inventory.SLOT_OFFHAND)) return;
        ItemStack held = inventory.getItem(button);
        if (DungeonChestEmeralds.banks(held)) {
            setEmeralds(emeralds() + held.getCount());
            inventory.setItem(button, ItemStack.EMPTY);
        } else if (held.isEmpty()) {
            DungeonChestEmeralds.Taken taken =
                DungeonChestEmeralds.take(emeralds(), (int) Math.min(emeralds(), SHOWN_CAP));
            setEmeralds(taken.bank());
            inventory.setItem(button, taken.out());
        }
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return !isEmeraldSlot(slot) && super.canDragTo(slot);
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return !isEmeraldSlot(slot) && super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    public boolean stillValid(Player player) {
        if (!player.isAlive() || !sameProfile(player)) return false;
        return blockEntity == null || Container.stillValidBlockEntity(blockEntity, player);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (player instanceof ServerPlayer serverPlayer && profile != null) {
            DungeonChestCommit.closed(serverPlayer, this);
            if (blockEntity != null) blockEntity.stopOpen(player);
        }
    }

    /**
     * Stages the chest in the store when it differs from what the store holds.
     *
     * @param keepHeld also put what is on the cursor in a free slot of the staged copy, as no player save
     *                 holds it. Once it is put down somewhere the chest is staged again without it.
     */
    void stageChanges(ServerPlayer player, boolean keepHeld) {
        List<ItemStack> now = contents(chest);
        long bank = emeralds;
        ItemStack held = getCarried();
        if (keepHeld && !held.isEmpty()) {
            if (DungeonChestEmeralds.banks(held)) bank += held.getCount();
            else now = DungeonChestSlots.withHeld(now, held);
        }
        if (bank == lastSavedEmeralds && sameStacks(lastSaved, now)) return;
        stage(player, now, bank);
    }

    private void stage(ServerPlayer player, List<ItemStack> items, long bank) {
        lastSaved = items;
        lastSavedEmeralds = bank;
        DungeonChestStore.DEFAULT.stage(player.getUUID(), profile,
            new DungeonChestStore.Chest(items, bank), player.registryAccess());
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

    /**
     * The emerald slot: its stack is the whole bank, it takes any number of emeralds, and a take goes through
     * {@link DungeonChestEmeralds#take}, so more than a stack comes out as diamond blocks.
     */
    private static final class EmeraldSlot extends Slot {
        private final DungeonChestMenu menu;

        EmeraldSlot(DungeonChestMenu menu) {
            super(new SimpleContainer(1), 0, EMERALD_X, EMERALD_Y);
            this.menu = menu;
        }

        @Override
        public ItemStack getItem() {
            return menu.shownEmeralds();
        }

        @Override
        public void set(ItemStack stack) {
            if (!stack.isEmpty() && !stack.is(Items.EMERALD)) return;
            // The change in what the stack shows, so a bank bigger than the stack can show keeps the rest.
            menu.setEmeralds(menu.emeralds() + stack.getCount() - menu.shownEmeralds().getCount());
        }

        @Override
        public ItemStack remove(int amount) {
            DungeonChestEmeralds.Taken taken = DungeonChestEmeralds.take(menu.emeralds(), amount);
            menu.setEmeralds(taken.bank());
            return taken.out();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return DungeonChestEmeralds.banks(stack);
        }

        @Override
        public int getMaxStackSize() {
            return SHOWN_CAP;
        }

        @Override
        public int getMaxStackSize(ItemStack stack) {
            return SHOWN_CAP;
        }

        @Override
        public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
            return Pair.of(InventoryMenu.BLOCK_ATLAS, EMPTY_EMERALD_ICON);
        }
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
