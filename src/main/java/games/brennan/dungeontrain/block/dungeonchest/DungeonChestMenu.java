package games.brennan.dungeontrain.block.dungeonchest;

import com.mojang.datafixers.util.Pair;
import games.brennan.dungeontrain.advancement.EmeraldAdvancements;
import games.brennan.dungeontrain.advancement.GreenKeyReveal;
import games.brennan.dungeontrain.difficulty.DifficultyProgression;
import games.brennan.dungeontrain.backup.PlayerBackupEvents;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.player.LifeKey;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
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
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/**
 * The Dungeon Chest screen's container: the chest's sets of gear and its keys ({@link DungeonChestSlots}), its
 * emerald count ({@link DungeonChestEmeralds}) over the player inventory. The emerald count is a slot like
 * any other ({@link EmeraldSlot}), whose stack is the whole bank: it takes any number of emeralds, and a
 * take of more than a stack comes out as emerald blocks. Edible Backpacks' slots come last, as on an ordinary
 * chest; it draws their panels on any menu that has them.
 *
 * <p>One set shows at a time ({@link #page()}); the others' slots are there but inactive. Gear above the
 * player's level is paid for from the bank as it is taken ({@link DungeonChestLevels}, {@link DungeonChestTolls}),
 * which the server settles after every click; the client only knows the prices. In the tribute room nothing
 * costs, and the client is told the carriage each is free from instead ({@link #freeFrom}).</p>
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

    /** Menu button: buy the next set. A button below it turns to that page. */
    public static final int BUY_BUTTON = 100;

    /** Synced numbers besides the count: the sets owned and shown, and 1 once the green key spot shows. */
    private static final int SETS = 0, SHOWN = 1, GREEN_KEY = 2, STATE_PARTS = 3;

    /** The green key's slot: hidden until the player's first green key ({@link GreenKeyReveal}). */
    public static final int GREEN_KEY_SLOT = DungeonChestSlots.FIRST_KEY_SLOT + 2;

    /** A price travels as two 16-bit data slots, and so does a carriage. */
    private static final int NUMBER_PARTS = 2;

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

    /** The outline of gear column {@code column} (0..8), for a set that has no slots yet. */
    public static ResourceLocation emptyIcon(int column) {
        return EMPTY_ICONS.get(column);
    }

    /** Marks the life of something put in on a tribute visit. */
    private static final String VISIT = ":visit";

    private static ResourceLocation emptyIcon(String name) {
        return ResourceLocation.fromNamespaceAndPath(games.brennan.dungeontrain.DungeonTrain.MOD_ID, "item/" + name);
    }

    private final Container chest;
    private final DungeonChestBlockEntity blockEntity;
    private final String profile;
    /** What the store holds for this chest now: what it opened with, or what was last staged. */
    private DungeonChestStore.Chest lastSaved;
    /** Server side: the banked emeralds. */
    private long emeralds;
    /** The set on screen, 0-based. Each side keeps its own, turned by the same button. */
    private int page;
    /** Server side: the life items are put in during, the one they are free in, and which each slot's is from. */
    private String life = "";
    private String depositLife = "";
    private DungeonChestTolls tolls;
    /** The sets owned and shown ({@link #SETS}). */
    private final ContainerData state = new SimpleContainerData(STATE_PARTS);
    /** Per chest slot: what its item costs to take now, 0 when it is free, low half first. */
    private final ContainerData prices = new SimpleContainerData(CHEST_SLOTS * NUMBER_PARTS);
    /** Per chest slot, on a tribute visit only: the carriage its item is free from, 0 for none to show. */
    private final ContainerData freeFrom = new SimpleContainerData(CHEST_SLOTS * NUMBER_PARTS);
    /** Client side: the banked emeralds as the server last sent them. */
    private final ContainerData emeraldData;

    /** Client side: a stand-in container the slot sync fills. */
    public static DungeonChestMenu client(int id, Inventory inventory) {
        return new DungeonChestMenu(id, inventory, new SimpleContainer(CHEST_SLOTS),
            DungeonChestStore.Chest.empty(), null, null);
    }

    /**
     * Server side: {@code player}'s chest on {@code profile}, opened at {@code blockEntity}. {@code kept} is
     * the chest as {@link DungeonChestStore#tryLoad} read it: the caller checks that it could be read at all.
     */
    static DungeonChestMenu server(int id, Inventory inventory, DungeonChestBlockEntity blockEntity, String profile,
                                   DungeonChestStore.Chest kept) {
        Player player = inventory.player;
        DungeonChestMenu menu = new DungeonChestMenu(id, inventory, holding(kept), kept, blockEntity, profile);
        if (player instanceof ServerPlayer sp) menu.startLife(sp);
        if (!kept.spill().isEmpty() && player instanceof ServerPlayer sp) {
            // What the retired Tribute Key slot held that the Trial Key slot couldn't take: to the player,
            // and the chest saved without it.
            for (ItemStack stack : kept.spill()) inventory.placeItemBackInInventory(stack.copy());
            menu.stage(sp, menu.lastSaved);
        }
        return menu;
    }

    private DungeonChestMenu(int id, Inventory inventory, Container chest, DungeonChestStore.Chest kept,
                             DungeonChestBlockEntity blockEntity, String profile) {
        this(ModMenuTypes.DUNGEON_CHEST.get(), id, inventory, chest, kept, blockEntity, profile, true);
    }

    /**
     * The chest with no block behind it, for a screen of its own ({@code tribute.stash.TributeStashMenu}): the
     * player's slots keep their numbers but are out of use, and what the screen adds comes after them.
     *
     * @param kept    the chest as stored, or an empty one on the client
     * @param profile its profile, or null on the client
     */
    protected DungeonChestMenu(MenuType<?> type, int id, Inventory inventory, DungeonChestStore.Chest kept,
                               @Nullable String profile) {
        this(type, id, inventory, holding(kept), kept, null, profile, false);
        if (profile != null && inventory.player instanceof ServerPlayer sp) startLife(sp);
    }

    /** The slots' own copies of {@code kept}'s stacks: a shared one, changed in a slot, would never count as unsaved. */
    static SimpleContainer holding(DungeonChestStore.Chest kept) {
        SimpleContainer chest = new SimpleContainer(CHEST_SLOTS);
        for (int i = 0; i < CHEST_SLOTS; i++) chest.setItem(i, kept.items().get(i).copy());
        return chest;
    }

    private DungeonChestMenu(MenuType<?> type, int id, Inventory inventory, Container chest, DungeonChestStore.Chest kept,
                             DungeonChestBlockEntity blockEntity, String profile, boolean playerSlots) {
        super(type, id);
        checkContainerSize(chest, CHEST_SLOTS);
        this.chest = chest;
        this.blockEntity = blockEntity;
        this.profile = profile;
        this.lastSaved = kept;
        this.emeralds = kept.emeralds();
        this.tolls = DungeonChestTolls.opened(kept.lives());
        state.set(SETS, kept.sets());
        state.set(SHOWN, kept.shown());
        this.emeraldData = profile == null ? new SimpleContainerData(COUNT_PARTS) : serverCount();
        if (blockEntity != null) blockEntity.startOpen(inventory.player);
        for (int i = 0; i < DungeonChestSlots.FIRST_KEY_SLOT; i++) {
            addSlot(new ChestSlot(this, i, ROW_X + i * 18, ROW_Y));
        }
        for (int i = DungeonChestSlots.FIRST_KEY_SLOT; i < DungeonChestSlots.BASE; i++) {
            addSlot(new ChestSlot(this, i, KEY_X + (i - DungeonChestSlots.FIRST_KEY_SLOT) * 18, KEY_Y));
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(playerSlot(inventory, col + row * 9 + 9, 8 + col * 18, INVENTORY_Y + row * 18, playerSlots));
            }
        }
        for (int col = 0; col < 9; col++) addSlot(playerSlot(inventory, col, 8 + col * 18, HOTBAR_Y, playerSlots));
        addSlot(new EmeraldSlot(this));
        for (int i = DungeonChestSlots.BASE; i < CHEST_SLOTS; i++) {
            addSlot(new ChestSlot(this, i, ROW_X + DungeonChestSlots.column(i) * 18, ROW_Y));
        }
        if (playerSlots) BackpackSlotAppender.append((AbstractContainerMenuAccessor) this, inventory.player);
        addDataSlots(emeraldData);
        addDataSlots(state);
        addDataSlots(prices);
        addDataSlots(freeFrom);
    }

    private static Slot playerSlot(Inventory inventory, int index, int x, int y, boolean inUse) {
        return inUse ? new Slot(inventory, index, x, y) : new UnusedSlot(inventory, index, x, y);
    }

    /**
     * The chest was opened: notes which life {@code player} is on, and what is banked. What goes in on a tribute visit is marked apart, or it would stay
     * free after it: on a server the life it happens in is the one they play next.
     */
    private void startLife(ServerPlayer player) {
        life = LifeKey.of(player);
        depositLife = TributeRoomVisitSessions.isVisiting(player.getUUID()) ? life + VISIT : life;
        refresh(player);
        EmeraldAdvancements.onBanked(player, emeralds);
    }

    /** The set on screen, 0-based. */
    public int page() {
        return page;
    }

    /** How many sets the player has. */
    public int sets() {
        return DungeonChestSets.clamp(state.get(SETS));
    }

    /** Whether the green key spot shows: the player has found a green key, in this life or any other. */
    public boolean showsGreenKey() {
        return state.get(GREEN_KEY) != 0;
    }

    /** How many pages there are to turn: the sets they have, and the next one once it shows. */
    public int shownSets() {
        return Math.max(sets(), DungeonChestSets.clamp(state.get(SHOWN)));
    }

    /** The chest slot ({@link DungeonChestSlots}) {@code slot} shows, or -1 for any other slot. */
    public static int chestSlot(Slot slot) {
        return slot instanceof ChestSlot chestSlot ? chestSlot.chestIndex : -1;
    }

    /** What taking chest slot {@code index}'s item now costs, 0 when it is free. */
    public int price(int index) {
        return chest.getItem(index).isEmpty() ? 0 : number(prices, index);
    }

    /** On a tribute visit, the carriage chest slot {@code index}'s item is free from; 0 off one, or if it always is. */
    public int freeFrom(int index) {
        return chest.getItem(index).isEmpty() ? 0 : number(freeFrom, index);
    }

    private static int number(ContainerData data, int index) {
        int low = data.get(index * NUMBER_PARTS), high = data.get(index * NUMBER_PARTS + 1);
        return high << 16 | low & 0xFFFF;
    }

    private static void setNumber(ContainerData data, int index, int value) {
        data.set(index * NUMBER_PARTS, value & 0xFFFF);
        data.set(index * NUMBER_PARTS + 1, value >>> 16);
    }

    /** Server side: works out what the client is told: the prices, the carriages and whether a new set shows. */
    private void refresh(ServerPlayer player) {
        int level = DifficultyProgression.playerTier(player);
        boolean visiting = TributeRoomVisitSessions.isVisiting(player.getUUID());
        state.set(SHOWN, DungeonChestSets.shown(sets(), shownSets(), contents(chest), emeralds));
        // Never hidden again once shown; a chest that already holds a green key (stored before the spot was
        // hidden) shows it too.
        if (!showsGreenKey() && (GreenKeyReveal.hasFound(player) || !chest.getItem(GREEN_KEY_SLOT).isEmpty())) {
            state.set(GREEN_KEY, 1);
        }
        for (int i = 0; i < CHEST_SLOTS; i++) {
            ItemStack stack = chest.getItem(i);
            String putIn = tolls.lives().get(i);
            // Nothing costs in the tribute room: what is carried out of it is lost, so a take there only rearranges.
            boolean free = visiting || !putIn.isEmpty() && putIn.equals(life);
            setNumber(prices, i, free ? 0 : DungeonChestLevels.price(stack, level));
            setNumber(freeFrom, i, visiting ? DifficultyProgression.carriageForTier(DungeonChestLevels.of(stack)) : 0);
        }
    }

    /** Server side: charges for what a click did to the slots, which stood at {@code before}. */
    private void settle(ServerPlayer player, List<ItemStack> before, int[] prices) {
        tolls = tolls.settle(before, contents(chest), i -> prices[i], depositLife);
        setEmeralds(emeralds + tolls.bankChange());
        refresh(player);
    }

    /** Whether items and emeralds move in and out here. Only some stash screens say no. */
    public boolean movesItems() {
        return true;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!sameProfile(player)) return false;
        if (id == BUY_BUTTON && !movesItems()) return false;
        if (id == BUY_BUTTON) return !(player instanceof ServerPlayer serverPlayer) || profile == null || buy(serverPlayer);
        if (id < 0 || id >= shownSets()) return false;
        page = id;
        return true;
    }

    /** Buys the next set, if it shows and the bank covers it, and saves it at once. */
    private boolean buy(ServerPlayer player) {
        if (!DungeonChestSets.canBuy(sets(), shownSets(), emeralds)) return false;
        // Emeralds banked just now are out of the saved inventory before a set is bought with them.
        if (savesBeforeBuying(TributeRoomVisitSessions.isVisiting(player.getUUID()), emeralds, storedEmeralds(player))) {
            DungeonChestCommit.now(player);
        }
        setEmeralds(emeralds - DungeonChestSets.price(sets()));
        state.set(SETS, sets() + 1);
        refresh(player);
        DungeonChestCommit.now(player);
        return true;
    }

    private long storedEmeralds(ServerPlayer player) {
        return DungeonChestStore.DEFAULT.tag(player.getUUID(), profile, true).getLong(DungeonChestStore.TAG_EMERALDS);
    }

    /**
     * Whether a save has to come before the one that buys a set: the bank holds more than its file, so some of it
     * is still in the saved inventory too. A visit's own record is left to work as it always has.
     */
    static boolean savesBeforeBuying(boolean visiting, long bank, long stored) {
        return visiting || bank > stored;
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
                setEmeralds(emeralds() + DungeonChestEmeralds.worth(stack));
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
    protected final void moveIntoChest(ItemStack stack) {
        for (int i : DungeonChestQuickMove.depositOrder(page, sets())) {
            if (stack.isEmpty()) return;
            int slot = DungeonChestQuickMove.menuSlot(i);
            if (DungeonChestSlots.accepts(i, stack) && price(i) == 0) moveItemStackTo(stack, slot, slot + 1, false);
        }
    }

    /** What is left of {@code stack}, from slot {@code index}: into the player's inventory or backpack. */
    protected void moveOutOf(int index, ItemStack stack) {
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
        if (!(player instanceof ServerPlayer serverPlayer) || profile == null) {
            click(slotId, button, clickType, player);
            return;
        }
        refresh(serverPlayer);
        List<ItemStack> before = contents(chest);
        int[] prices = IntStream.range(0, CHEST_SLOTS).map(this::price).toArray();
        click(slotId, button, clickType, player);
        settle(serverPlayer, before, prices);
    }

    private void click(int slotId, int button, ClickType clickType, Player player) {
        if (slotId == EMERALD_SLOT && clickType == ClickType.SWAP) {
            swapEmeralds(player.getInventory(), button);
        } else if (slotId == EMERALD_SLOT && clickType == ClickType.PICKUP && !getCarried().isEmpty()) {
            depositCarried(button);
        } else {
            super.clicked(slotId, button, clickType, player);
        }
    }

    /** Whether {@code player}'s run still opens the chest this menu was opened on. Always true on the client. */
    protected final boolean sameProfile(Player player) {
        return profile == null || !(player instanceof ServerPlayer serverPlayer)
            || profile.equals(DungeonChestStore.profileKey(serverPlayer));
    }

    /**
     * Something held clicked onto the emerald slot: emeralds (or blocks of them) bank, all of them on a left click, one on a right
     * click, however many are banked; anything else does nothing. (Vanilla would swap an emerald with other
     * components, a renamed one, for the bank's whole stack.)
     */
    private void depositCarried(int button) {
        ItemStack carried = getCarried();
        if (!DungeonChestEmeralds.banks(carried) || (button != 0 && button != 1)) return;
        int amount = button == 0 ? carried.getCount() : 1;
        setEmeralds(emeralds() + DungeonChestEmeralds.worth(carried.copyWithCount(amount)));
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
            setEmeralds(emeralds() + DungeonChestEmeralds.worth(held));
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
        // Nothing is paid for by a double-click, and nothing comes from a page that isn't on screen.
        return !isEmeraldSlot(slot) && slot.isActive() && (chestSlot(slot) < 0 || price(chestSlot(slot)) == 0)
            && super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    public boolean stillValid(Player player) {
        if (!player.isAlive() || !sameProfile(player)) return false;
        return blockEntity == null || Container.stillValidBlockEntity(blockEntity, player);
    }

    @Override
    public void removed(Player player) {
        if (player instanceof ServerPlayer serverPlayer && profile != null && serverPlayer.hasDisconnected()) {
            putBackHeld();
        }
        super.removed(player);
        if (player instanceof ServerPlayer serverPlayer && profile != null) {
            DungeonChestCommit.closed(serverPlayer, this);
            if (blockEntity != null) blockEntity.stopOpen(player);
        }
    }

    /**
     * Disconnected with something on the cursor: into the chest, where the saves before this already counted
     * it ({@link #stageChanges}), not dropped on the floor of a world that may not outlast the run. What the
     * chest has no room for is still dropped.
     */
    private void putBackHeld() {
        ItemStack held = getCarried();
        if (held.isEmpty()) return;
        if (DungeonChestEmeralds.banks(held)) {
            setEmeralds(emeralds() + DungeonChestEmeralds.worth(held));
            setCarried(ItemStack.EMPTY);
            return;
        }
        ItemStack rest = held.copy();
        moveIntoChest(rest);
        setCarried(rest);
    }

    /**
     * Stages the chest in the store when it differs from what the store holds.
     *
     * @param keepHeld also put what is on the cursor in a free slot of the staged copy, as no player save
     *                 holds it. Once it is put down somewhere the chest is staged again without it.
     */
    protected void stageChanges(ServerPlayer player, boolean keepHeld) {
        List<ItemStack> now = contents(chest);
        DungeonChestTolls kept = tolls;
        long bank = emeralds;
        ItemStack held = getCarried();
        if (keepHeld && !held.isEmpty()) {
            if (DungeonChestEmeralds.banks(held)) {
                bank += DungeonChestEmeralds.worth(held);
            } else {
                List<ItemStack> with = DungeonChestSlots.withHeld(now, held, sets());
                // As if it were put in: free this life.
                kept = tolls.settle(now, with, i -> 0, depositLife);
                now = with;
            }
        }
        DungeonChestStore.Chest chestNow =
            new DungeonChestStore.Chest(now, kept.lives(), bank, sets(), shownSets(), List.of());
        if (!isSaved(chestNow)) stage(player, chestNow);
    }

    private void stage(ServerPlayer player, DungeonChestStore.Chest now) {
        lastSaved = now;
        DungeonChestStore.DEFAULT.stage(player.getUUID(), profile,
            new DungeonChestStore.Chest(now.items(), now.lives(), now.emeralds(), now.sets(), now.shown(), List.of()),
            player.registryAccess());
        PlayerBackupEvents.keptChestChanged(player.getUUID());
        EmeraldAdvancements.onBanked(player, now.emeralds());
    }

    private boolean isSaved(DungeonChestStore.Chest now) {
        return sameChest(now, lastSaved);
    }

    /** Whether {@code a} and {@code b} hold the same, down to each stack's count. */
    static boolean sameChest(DungeonChestStore.Chest a, DungeonChestStore.Chest b) {
        return a.emeralds() == b.emeralds() && a.sets() == b.sets() && a.shown() == b.shown()
            && a.lives().equals(b.lives()) && sameStacks(a.items(), b.items());
    }

    static List<ItemStack> contents(Container container) {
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

    /** Whether the chest holds nothing at all: no gear, no keys, no emeralds. */
    public boolean isChestEmpty() {
        return emeralds() <= 0 && chest.isEmpty();
    }

    /** A player slot on a screen that doesn't show their inventory: never drawn, clicked or filled. */
    private static final class UnusedSlot extends Slot {
        UnusedSlot(Container inventory, int index, int x, int y) {
            super(inventory, index, x, y);
        }

        @Override
        public boolean isActive() {
            return false;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }
    }

    /**
     * The emerald slot: its stack is the whole bank, it takes any number of emeralds, and a take goes through
     * {@link DungeonChestEmeralds#take}, so more than a stack comes out as emerald blocks.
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
            if (stack.is(Items.EMERALD_BLOCK)) {
                menu.setEmeralds(menu.emeralds() + DungeonChestEmeralds.worth(stack));
                return;
            }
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

    /**
     * A chest slot: takes only what {@link DungeonChestSlots} lets it, keeps what the bank can't pay for, and
     * shows its outline when empty. Only there while its set is on screen; a set not bought yet has none.
     */
    private static final class ChestSlot extends Slot {
        private final DungeonChestMenu menu;
        private final int chestIndex;

        ChestSlot(DungeonChestMenu menu, int index, int x, int y) {
            super(menu.chest, index, x, y);
            this.menu = menu;
            this.chestIndex = index;
        }

        @Override
        public boolean isActive() {
            if (chestIndex == GREEN_KEY_SLOT && !menu.showsGreenKey()) return false;
            int set = DungeonChestSlots.set(chestIndex);
            return set < 0 || set == menu.page && set < menu.sets();
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            if (chestIndex == GREEN_KEY_SLOT && !menu.showsGreenKey()) return false;
            return DungeonChestSlots.set(chestIndex) < menu.sets() && DungeonChestSlots.accepts(chestIndex, stack);
        }

        @Override
        public boolean mayPickup(Player player) {
            return menu.price(chestIndex) <= menu.emeralds();
        }

        @Override
        public int getMaxStackSize() {
            return DungeonChestSlots.isArmour(chestIndex) ? 1 : super.getMaxStackSize();
        }

        @Override
        public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
            return Pair.of(InventoryMenu.BLOCK_ATLAS, EMPTY_ICONS.get(DungeonChestSlots.column(chestIndex)));
        }
    }
}
