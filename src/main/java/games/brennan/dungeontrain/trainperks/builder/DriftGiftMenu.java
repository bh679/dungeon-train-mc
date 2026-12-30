package games.brennan.dungeontrain.trainperks.builder;

import games.brennan.dungeontrain.discord.WorldInfoReporter;
import games.brennan.dungeontrain.narrative.PluralRules;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.BackpackContents;
import games.brennan.dungeontrain.registry.ModMenuTypes;
import games.brennan.ediblebackpacks.menu.BackpackSlotAppender;
import games.brennan.ediblebackpacks.menu.WorkstationQuickMove;
import games.brennan.ediblebackpacks.mixin.AbstractContainerMenuAccessor;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.slf4j.Logger;

/**
 * The container menu Drift Gift Repaid opens instead of the vanilla one on a drifting carriage's
 * storage: the real container in vanilla's 9-wide chest layout, the player inventory where
 * {@code ChestMenu} puts it, and one extra <b>gift slot</b> outside the window. Edible Backpacks' slots
 * come last, as on a vanilla chest; it draws their panels on any menu that has them. A stack placed in the
 * gift slot is moved into the container (as much as fits), marked {@link DriftGiftTag paid}, and the
 * player is paid {@link DriftGiftPayout} sixteenths per item in emeralds; what does not fit stays in the
 * gift slot and is handed back when the menu closes.
 *
 * <p>Taking a paid stack back out charges the payer the same sixteenths (ledger first, then emeralds
 * from the inventory), and the slot refuses the pickup when they cannot cover it. Someone else's paid
 * gift is free to take but keeps its mark, so it is never paid for again. A marked stack, or a
 * container with anything in it, is accepted as a gift but not paid for, and payouts stop at
 * {@link DriftGiftPayout#LIFE_CAP_SIXTEENTHS} a life. After every click {@link DriftGiftHoldings}
 * settles any paid stack the payer ended up holding. The existing drifting-carriage close hook
 * ({@code SharedCarriageAdvancementEvents.onContainerClose}) still sees the contents go up, so the
 * gift uploads and the gift advancement fires as it would from a vanilla chest.</p>
 */
public final class DriftGiftMenu extends AbstractContainerMenu {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String KEY_SLOT_TOOLTIP = "gui.dungeontrain.drift_gift.slot";
    public static final String KEY_PAID = "message.dungeontrain.drift_gift.paid";
    public static final String KEY_BANKED = "message.dungeontrain.drift_gift.banked";
    public static final String KEY_CHARGED = "message.dungeontrain.drift_gift.charged";
    public static final String KEY_CANNOT_AFFORD = "message.dungeontrain.drift_gift.cannot_afford";

    /** Vanilla chest window width. */
    public static final int WINDOW_WIDTH = 176;
    public static final int MAX_ROWS = 6;
    /** The player's 27 + 9 slots. */
    static final int INVENTORY_SLOTS = 36;

    private final Container container;
    private final SimpleContainer gift = new SimpleContainer(1);
    private final int rows;
    private final int rank;
    private final Player player;
    private boolean processing = false;

    DriftGiftMenu(int containerId, Inventory inventory, Container container, int rows, int rank) {
        super(ModMenuTypes.DRIFT_GIFT.get(), containerId);
        checkContainerSize(container, rows * 9);
        this.container = container;
        this.rows = rows;
        this.rank = rank;
        this.player = inventory.player;
        container.startOpen(inventory.player);

        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new ContainerSlot(container, col + row * 9, 8 + col * 18, 18 + row * 18));
            }
        }
        addSlot(new GiftSlot(gift, 0, 0, 0)); // the screen places it: placeGiftSlot
        int rowsOffset = (rows - 4) * 18;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, 103 + row * 18 + rowsOffset));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, 8 + col * 18, 161 + rowsOffset));
        }
        BackpackSlotAppender.append((AbstractContainerMenuAccessor) (AbstractContainerMenu) this, inventory.player);
    }

    /** Client side: rebuilt from the open-screen data with a stand-in container. */
    public static DriftGiftMenu fromNetwork(int containerId, Inventory inventory, RegistryFriendlyByteBuf buf) {
        int rows = Math.clamp(buf.readVarInt(), 1, MAX_ROWS);
        int rank = buf.readVarInt();
        return new DriftGiftMenu(containerId, inventory, new SimpleContainer(rows * 9), rows, rank);
    }

    /** Open the menu over {@code container} for {@code player}. {@code container.getContainerSize()} must be 9..54, a multiple of 9. */
    public static void open(ServerPlayer player, Container container, Component title, int rank) {
        int rows = container.getContainerSize() / 9;
        player.openMenu(new SimpleMenuProvider(
                (id, inv, p) -> new DriftGiftMenu(id, inv, container, rows, rank), title),
            buf -> {
                buf.writeVarInt(rows);
                buf.writeVarInt(rank);
            });
    }

    /** Whether a container of this size can be shown: vanilla's 9-wide layout, up to six rows. */
    public static boolean supports(int containerSize) {
        return containerSize >= 9 && containerSize <= MAX_ROWS * 9 && containerSize % 9 == 0;
    }

    public int rows() {
        return rows;
    }

    public int rank() {
        return rank;
    }

    /** Payout percentage, for the tooltip. */
    public int ratePercent() {
        return DriftGiftPayout.ratePercent(rank);
    }

    public int giftSlotIndex() {
        return rows * 9;
    }

    /** Client: put the gift slot at {@code x}, {@code y} from the window's corner. A slot's place is final, so it is a new slot. */
    public void placeGiftSlot(int x, int y) {
        GiftSlot placed = new GiftSlot(gift, 0, x, y);
        placed.index = giftSlotIndex();
        slots.set(placed.index, placed);
    }

    private int containerSlots() {
        return rows * 9;
    }

    int inventoryStart() {
        return containerSlots() + 1;
    }

    /** Exclusive end of the player's own slots; the backpack's start here. */
    int inventoryEnd() {
        return inventoryStart() + INVENTORY_SLOTS;
    }

    // ---------------- The gift ----------------

    /**
     * Move whatever sits in the gift slot into the container and pay for it. Server only. A stack
     * that was paid for before, or a container holding anything, goes in unpaid and unmarked; past
     * the per-life cap the rest goes in unpaid too.
     */
    private void processGift() {
        if (processing || gift.getItem(0).isEmpty()) return;
        if (player.level().isClientSide() || !(player instanceof ServerPlayer sp)) return;
        processing = true;
        try {
            // At most two passes: the part the cap still pays for, then the rest unpaid.
            for (int pass = 0; pass < 2 && !gift.getItem(0).isEmpty(); pass++) {
                if (!insertGift(sp, gift.getItem(0))) return; // no room: the rest stays for the player to take back
            }
        } finally {
            processing = false;
        }
    }

    /** One insert of (part of) {@code offered}; false when nothing could move. */
    private boolean insertGift(ServerPlayer sp, ItemStack offered) {
        boolean payable = DriftGiftRules.payable(DriftGiftTag.of(offered) != null, DriftGiftHoldings.holdsContents(offered));
        int perItem = payable ? DriftGiftPayout.perItem(DriftGiftValue.sixteenthsPerItem(offered), rank) : 0;
        int paidCount = DriftGiftRules.itemsPayable(DriftGiftHoldings.paidThisLife(sp),
                DriftGiftPayout.LIFE_CAP_SIXTEENTHS, perItem, offered.getCount());
        boolean paid = paidCount > 0;
        int offeredCount = paid ? paidCount : offered.getCount();
        ItemStack toInsert = offered.copyWithCount(offeredCount);
        if (paid) DriftGiftTag.apply(toInsert, DriftGiftTag.of(sp.getUUID(), perItem));
        ItemStack left = HopperBlockEntity.addItem(null, container, toInsert, null);
        int moved = offeredCount - left.getCount();
        if (moved <= 0) return false;
        int remaining = offered.getCount() - moved;
        gift.setItem(0, remaining <= 0 ? ItemStack.EMPTY : offered.copyWithCount(remaining));
        container.setChanged();
        if (paid) pay(sp, (long) perItem * moved);
        LOGGER.debug("[DungeonTrain] drift gift: {} x{} by {} -> {} sixteenths/item (rank {}, paid {})",
                offered.getItem(), moved, sp.getGameProfile().getName(), perItem, rank, paid);
        return true;
    }

    private static void pay(ServerPlayer sp, long sixteenths) {
        if (sixteenths <= 0) return;
        DriftGiftLedger.Move m = DriftGiftLedger.credit(DriftGiftLedger.balance(sp.getUUID()), sixteenths);
        DriftGiftLedger.setBalance(sp.getUUID(), m.balance());
        DriftGiftHoldings.recordPaid(sp, sixteenths);
        if (m.emeralds() > 0) {
            giveEmeralds(sp, m.emeralds());
            sp.displayClientMessage(PluralRules.clause(WorldInfoReporter.clientLanguage(sp), KEY_PAID, m.emeralds()), true);
        } else {
            sp.displayClientMessage(Component.translatable(KEY_BANKED, m.balance(), DriftGiftPayout.SIXTEENTHS_PER_EMERALD), true);
        }
    }

    private static void giveEmeralds(ServerPlayer sp, int count) {
        ItemStack emeralds = new ItemStack(Items.EMERALD, count);
        if (!sp.getInventory().add(emeralds) && !emeralds.isEmpty()) sp.drop(emeralds, false);
    }

    // ---------------- Taking a paid gift back ----------------

    /**
     * Emeralds the player holds, backpack included, for the affordability check. An emerald in the
     * backpack that is itself a paid gift doesn't count: it is a stack still to be settled.
     */
    static int emeraldsHeld(Player p) {
        int n = 0;
        for (ItemStack s : p.getInventory().items) if (s.is(Items.EMERALD)) n += s.getCount();
        for (ItemStack s : p.getInventory().offhand) if (s.is(Items.EMERALD)) n += s.getCount();
        for (ItemStack s : BackpackContents.stacks(p)) if (isSpendable(s)) n += s.getCount();
        return n;
    }

    static boolean canRepay(Player p, long sixteenths) {
        return DriftGiftLedger.canCharge(DriftGiftLedger.balance(p.getUUID()), sixteenths, emeraldsHeld(p));
    }

    /**
     * Charge the payer {@code sixteenths}: ledger first, then emeralds, the backpack's last. Caller checked {@link #canRepay}.
     * Server only: in singleplayer the client shares the ledger, and predicting a charge there would spend it twice.
     */
    static void chargeBack(Player p, long sixteenths) {
        if (sixteenths <= 0 || !(p instanceof ServerPlayer)) return;
        DriftGiftLedger.Move m = DriftGiftLedger.charge(DriftGiftLedger.balance(p.getUUID()), sixteenths);
        DriftGiftLedger.setBalance(p.getUUID(), m.balance());
        DriftGiftHoldings.recordCharged(p, sixteenths);
        int toRemove = m.emeralds();
        if (toRemove > 0) {
            toRemove -= removeEmeralds(p.getInventory().items, toRemove);
            if (toRemove > 0) toRemove -= removeEmeralds(p.getInventory().offhand, toRemove);
            if (toRemove > 0) removeBackpackEmeralds(p, toRemove);
            if (p instanceof ServerPlayer sp) {
                sp.displayClientMessage(PluralRules.clause(WorldInfoReporter.clientLanguage(sp), KEY_CHARGED, m.emeralds()), true);
            }
        }
    }

    private static int removeEmeralds(java.util.List<ItemStack> stacks, int count) {
        int removed = 0;
        for (ItemStack s : stacks) {
            if (removed >= count || !s.is(Items.EMERALD)) continue;
            int take = Math.min(count - removed, s.getCount());
            s.shrink(take);
            removed += take;
        }
        return removed;
    }

    private static boolean isSpendable(ItemStack stack) {
        return stack.is(Items.EMERALD) && !isMarked(stack);
    }

    private static void removeBackpackEmeralds(Player p, int count) {
        int[] left = {count};
        BackpackContents.edit(p, s -> {
            if (left[0] <= 0 || !isSpendable(s)) return false;
            int take = Math.min(left[0], s.getCount());
            s.shrink(take);
            left[0] -= take;
            return true;
        });
    }

    /**
     * Settle the mark on a stack the player is taking: charge the payer and clear it (false, and
     * nothing charged, when they cannot cover it). Anyone else takes it free and it keeps its mark,
     * so it can never be paid for again.
     */
    static boolean settleTake(Player p, ItemStack taken) {
        DriftGiftTag tag = DriftGiftTag.of(taken);
        if (tag == null || !tag.paidTo(p.getUUID())) return true;
        long charge = tag.chargeFor(taken.getCount());
        if (!canRepay(p, charge)) {
            if (p instanceof ServerPlayer sp) sp.displayClientMessage(Component.translatable(KEY_CANNOT_AFFORD), true);
            return false;
        }
        chargeBack(p, charge);
        DriftGiftTag.clear(taken);
        return true;
    }

    private static boolean isMarked(ItemStack stack) {
        return DriftGiftTag.of(stack) != null;
    }

    // ---------------- Menu plumbing ----------------

    /**
     * Refuse a carried container (a bundle) clicked onto a paid stack, which could scoop it with no
     * slot hook running; then, server side, settle any paid stack the click left in the payer's hands.
     */
    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player p) {
        if (slotId >= 0 && slotId < containerSlots()
                && DriftGiftRules.refuseClick(isMarked(slots.get(slotId).getItem()),
                        DriftGiftHoldings.isContainer(getCarried()))) {
            return;
        }
        super.clicked(slotId, button, clickType, p);
        if (p instanceof ServerPlayer sp) DriftGiftHoldings.settleHeld(sp, this);
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack carried, Slot slot) {
        if (slot instanceof ContainerSlot && isMarked(slot.getItem())) return false;
        return super.canTakeItemForPickAll(carried, slot);
    }

    @Override
    public boolean stillValid(Player p) {
        return container.stillValid(p);
    }

    /**
     * As in a vanilla chest with a backpack: out of the container to the inventory, everything else into
     * the container, and the backpack takes what is left over. Never into the gift slot: paying is the
     * deliberate drop into that one slot.
     */
    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack moving = slot.getItem();
        int chest = containerSlots();
        if (index < chest) return quickMoveOutOfContainer(p, slot, moving);
        if (index == giftSlotIndex()) {
            ItemStack result = moving.copy();
            if (!moveToPlayer(moving)) return ItemStack.EMPTY;
            slot.setChanged();
            return result;
        }
        if (index >= inventoryEnd()) {
            ItemStack unpacked = WorkstationQuickMove.fromBackpack(slots, this::moveItemStackTo, index,
                    inventoryStart(), inventoryEnd(), stack -> moveItemStackTo(stack, 0, chest, false));
            return unpacked == null ? ItemStack.EMPTY : unpacked;
        }
        ItemStack result = moving.copy();
        if (!moveItemStackTo(moving, 0, chest, false)) {
            ItemStack packed = WorkstationQuickMove.overflowIntoBackpack(slots, this::moveItemStackTo, index, -1, inventoryEnd());
            return packed == null ? ItemStack.EMPTY : packed;
        }
        if (moving.isEmpty()) slot.setByPlayer(ItemStack.EMPTY); else slot.setChanged();
        return result;
    }

    /** Into the inventory, hotbar first as vanilla does, then the backpack; whether any moved. */
    private boolean moveToPlayer(ItemStack stack) {
        boolean moved = moveItemStackTo(stack, inventoryStart(), inventoryEnd(), true);
        if (!stack.isEmpty()) moved |= moveItemStackTo(stack, inventoryEnd(), slots.size(), false);
        return moved;
    }

    /**
     * Shift-click out of the container: a paid stack is charged for what actually moves and loses its
     * mark on the way (vanilla's quick-move never calls {@code onTake}, so it is settled here).
     */
    private ItemStack quickMoveOutOfContainer(Player p, Slot slot, ItemStack moving) {
        DriftGiftTag tag = DriftGiftTag.of(moving);
        int before = moving.getCount();
        if (tag != null && tag.paidTo(p.getUUID()) && !canRepay(p, tag.chargeFor(before))) {
            if (p instanceof ServerPlayer sp) sp.displayClientMessage(Component.translatable(KEY_CANNOT_AFFORD), true);
            return ItemStack.EMPTY;
        }
        boolean payer = tag != null && tag.paidTo(p.getUUID());
        ItemStack stripped = moving.copy();
        if (payer) DriftGiftTag.clear(stripped); // anyone else takes it with its mark on
        if (!moveToPlayer(stripped)) return ItemStack.EMPTY;
        int moved = before - stripped.getCount();
        if (moved <= 0) return ItemStack.EMPTY;
        if (payer) chargeBack(p, tag.chargeFor(moved));
        if (stripped.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            if (payer) DriftGiftTag.apply(stripped, tag);
            slot.set(stripped);
        }
        return moving.copy();
    }

    @Override
    public void removed(Player p) {
        super.removed(p);
        container.stopOpen(p);
        clearContainer(p, gift); // whatever did not fit goes back to the player, never lost
        if (p instanceof ServerPlayer sp) DriftGiftHoldings.settleHeld(sp, null);
    }

    /** A slot over the real container that settles paid marks on pickup. */
    private final class ContainerSlot extends Slot {
        ContainerSlot(Container c, int index, int x, int y) {
            super(c, index, x, y);
        }

        /**
         * The container's own rule (a shulker box takes no shulker box), and onto a paid stack only
         * more of that very stack: anything else would swap it into the cursor with no take hook.
         */
        @Override
        public boolean mayPlace(ItemStack stack) {
            if (!container.canPlaceItem(getContainerSlot(), stack)) return false;
            if (container instanceof ShulkerBoxBlockEntity && !stack.getItem().canFitInsideContainerItems()) return false;
            ItemStack here = getItem();
            return DriftGiftRules.mayPlaceOnto(isMarked(here), ItemStack.isSameItemSameComponents(here, stack));
        }

        @Override
        public boolean mayPickup(Player p) {
            DriftGiftTag tag = DriftGiftTag.of(getItem());
            if (tag == null || !tag.paidTo(p.getUUID())) return true;
            return canRepay(p, tag.chargeFor(getItem().getCount()));
        }

        @Override
        public void onTake(Player p, ItemStack taken) {
            settleTake(p, taken);
            super.onTake(p, taken);
        }
    }

    /** The one slot that pays. Anything set into it is processed at once. */
    private final class GiftSlot extends Slot {
        GiftSlot(Container c, int index, int x, int y) {
            super(c, index, x, y);
        }

        @Override
        public void set(ItemStack stack) {
            super.set(stack);
            processGift();
        }

        @Override
        public void setChanged() {
            super.setChanged();
            processGift();
        }
    }
}
