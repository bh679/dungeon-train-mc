package games.brennan.dungeontrain.trader.consign;

import games.brennan.dungeontrain.market.HackedTradeCheck;
import games.brennan.dungeontrain.registry.ModMenuTypes;
import games.brennan.dungeontrain.trader.broker.BrokerEntity;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The broker's window: Buy and Sell over one shared market ({@code market/MarketService}). Its only
 * real slots are the ones that hold items the player is about to hand over: the sell slot, the barter
 * book slot and eight offer slots. Which are live follows the {@link ConsignmentPane}; whatever sits in
 * a slot that goes away, or in any of them when the window closes however it closes, goes back to the
 * player (dropped if the inventory is full), never lost.
 *
 * <p>Everything else on screen (listings, offers, the "For you" strip) is market state the
 * {@link ConsignmentSession} pushes in a {@code ConsignmentStatePacket}; the client's actions come back
 * in a {@code ConsignmentActionPacket}.</p>
 */
public final class ConsignmentMenu extends AbstractContainerMenu {

    public static final int SELL_SLOT = 0;
    public static final int BOOK_SLOT = 1;
    public static final int OFFER_FIRST = 2;
    public static final int OFFER_SLOTS = 8;
    public static final int OWN_SLOTS = OFFER_FIRST + OFFER_SLOTS;
    private static final int INVENTORY_START = OWN_SLOTS;
    private static final int INVENTORY_END = INVENTORY_START + 36;
    /** Room to spare on the interaction reach, so a broker shuffling a step doesn't shut the window. */
    private static final double REACH_SLACK = 4.0;
    public static final int MAX_NAME_LENGTH = 64;

    private final Container own = new SimpleContainer(OWN_SLOTS);
    private final String brokerName;
    @Nullable private final BrokerEntity broker;
    @Nullable private final ConsignmentSession session;
    private ConsignmentPane pane;
    /** Client only: the latest state from the server (null until the first packet). */
    @Nullable private ConsignmentView view;
    /** Client only: the last state as JSON, so a push that leaves the listing or book out keeps them. */
    @Nullable private com.google.gson.JsonObject viewJson;
    /** Client only: the payment slots are hidden behind the viewer's own offer. */
    private boolean clientPaymentLocked;

    public static ConsignmentMenu fromNetwork(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        String name = buf.readUtf(MAX_NAME_LENGTH);
        ConsignmentPane pane = ConsignmentPane.byId(buf.readVarInt());
        return new ConsignmentMenu(id, inventory, name, pane, null, null);
    }

    public static void writeExtra(RegistryFriendlyByteBuf buf, String brokerName, ConsignmentPane pane) {
        String name = brokerName == null ? "" : brokerName;
        buf.writeUtf(name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name, MAX_NAME_LENGTH);
        buf.writeVarInt(pane.ordinal());
    }

    ConsignmentMenu(int id, Inventory inventory, String brokerName, ConsignmentPane pane,
                    @Nullable BrokerEntity broker, @Nullable ServerPlayer player) {
        super(ModMenuTypes.CONSIGNMENT.get(), id);
        this.brokerName = brokerName == null ? "" : brokerName;
        this.pane = pane;
        this.broker = broker;
        this.session = player == null || broker == null ? null : new ConsignmentSession(this, player, broker);
        // Server: this window holds the trader's pack open until it closes, whoever else is looking.
        if (session != null) broker.addViewer(this);
        addSlot(new PaneSlot(SELL_SLOT, ConsignmentLayout.SELL_X, ConsignmentLayout.SELL_Y));
        addSlot(new PaneSlot(BOOK_SLOT, ConsignmentLayout.ASK_X, ConsignmentLayout.ASK_Y));
        for (int i = 0; i < OFFER_SLOTS; i++) {
            addSlot(new PaneSlot(OFFER_FIRST + i, ConsignmentLayout.gridX(ConsignmentLayout.OFFER_X, i),
                ConsignmentLayout.gridY(ConsignmentLayout.OFFER_Y, i)));
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, col + row * 9 + 9, ConsignmentLayout.INVENTORY_X + col * 18,
                    ConsignmentLayout.INVENTORY_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, ConsignmentLayout.INVENTORY_X + col * 18, ConsignmentLayout.HOTBAR_Y));
        }
    }

    public String brokerName() {
        return brokerName;
    }

    public ConsignmentPane pane() {
        return pane;
    }

    /** Client: switch panes locally; the screen sends the same id as a container button. */
    public void setClientPane(ConsignmentPane next) {
        this.pane = next;
    }

    @Nullable
    public ConsignmentView view() {
        return view;
    }

    public void acceptView(ConsignmentView next) {
        this.view = next;
    }

    /** Client: the last state JSON received, or null. */
    @Nullable
    public com.google.gson.JsonObject viewJson() {
        return viewJson;
    }

    public void acceptViewJson(com.google.gson.JsonObject json) {
        this.viewJson = json;
    }

    /** Client: the payment slots are hidden (your own offer is shown in their place) or shown again. */
    public void setClientPaymentLocked(boolean locked) {
        this.clientPaymentLocked = locked;
    }

    /**
     * Whether the payment slots take nothing right now: the viewer's own offer on the selected listing is
     * shown in their place, so an item could only go somewhere they can't see.
     */
    public boolean paymentLocked() {
        return session != null ? session.selectedHasMyOffer() : clientPaymentLocked;
    }

    @Nullable
    ConsignmentSession session() {
        return session;
    }

    /** Whether own slot {@code index} takes items in the current pane. */
    public boolean isLive(int index) {
        return switch (pane) {
            case BUY_VIEW, BUY_OFFER -> index >= OFFER_FIRST && index < OWN_SLOTS;
            case SELL_NEW_ASK -> index == SELL_SLOT;
            case SELL_NEW_BARTER -> index == SELL_SLOT || index == BOOK_SLOT;
            default -> false;
        };
    }

    public ItemStack ownItem(int index) {
        return own.getItem(index);
    }

    /** The offer slots' contents, taken out of the menu (server: they are about to be handed over). */
    List<ItemStack> takeOfferItems() {
        List<ItemStack> out = new ArrayList<>();
        for (int i = OFFER_FIRST; i < OWN_SLOTS; i++) {
            ItemStack s = own.removeItemNoUpdate(i);
            if (!s.isEmpty()) out.add(s);
        }
        broadcastChanges();
        return out;
    }

    ItemStack takeOwn(int index) {
        ItemStack s = own.removeItemNoUpdate(index);
        broadcastChanges();
        return s;
    }

    /** A payment slot's flash after a ghost fill: nothing, some but not enough (orange), none at all (red). */
    public static final int FLASH_NONE = 0;
    public static final int FLASH_SHORT = 1;
    public static final int FLASH_MISSING = 2;

    /**
     * Fills payment slot {@code i} toward {@code want} of {@code ask} from the inventory (same item, same
     * components hash). Whatever else sits in that slot goes back to the inventory first. Returns the
     * flash: none when the slot now holds the full count, short when some, missing when none.
     */
    int fillFromInventory(Player player, int i, ItemStack ask, int want, java.util.function.Predicate<ItemStack> matches) {
        if (paymentLocked()) return FLASH_NONE;
        int slot = OFFER_FIRST + i;
        ItemStack current = own.getItem(slot);
        if (!current.isEmpty() && !matches.test(current)) {
            giveBack(player, own.removeItemNoUpdate(slot));
            current = ItemStack.EMPTY;
        }
        int have = current.isEmpty() ? 0 : current.getCount();
        int need = Math.max(0, want - have);
        var inv = player.getInventory();
        for (int k = 0; k < inv.items.size() && need > 0; k++) {
            ItemStack st = inv.items.get(k);
            if (st.isEmpty() || notTradable(st) || !matches.test(st)) continue;
            int take = Math.min(need, st.getCount());
            ItemStack moved = st.split(take);
            if (current.isEmpty()) current = moved;
            else current.grow(moved.getCount());
            need -= take;
        }
        own.setItem(slot, current);
        broadcastChanges();
        int got = current.isEmpty() ? 0 : current.getCount();
        return got >= want ? FLASH_NONE : got > 0 ? FLASH_SHORT : FLASH_MISSING;
    }

    /** Never goes in a market slot: untradable, or hacked and not verified (hack policy). */
    static boolean notTradable(ItemStack stack) {
        return Untradable.holds(stack) || HackedTradeCheck.holdsUnverifiedHack(stack);
    }

    /** Puts up to {@code want} of the matching item from the inventory on the cursor. False when there is none. */
    boolean pickToCursor(Player player, int want, java.util.function.Predicate<ItemStack> matches) {
        if (!getCarried().isEmpty() || paymentLocked()) return false;
        var inv = player.getInventory();
        ItemStack carried = ItemStack.EMPTY;
        int need = want;
        for (int k = 0; k < inv.items.size() && need > 0; k++) {
            ItemStack st = inv.items.get(k);
            if (st.isEmpty() || notTradable(st) || !matches.test(st)) continue;
            if (!carried.isEmpty() && !ItemStack.isSameItemSameComponents(carried, st)) continue;
            ItemStack moved = st.split(Math.min(need, st.getCount()));
            if (carried.isEmpty()) carried = moved;
            else carried.grow(moved.getCount());
            need -= moved.getCount();
        }
        if (carried.isEmpty()) return false;
        setCarried(carried);
        broadcastChanges();
        return true;
    }

    public static boolean isBook(ItemStack stack) {
        return stack.is(Items.WRITABLE_BOOK) || stack.is(Items.WRITTEN_BOOK);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        ConsignmentPane next = ConsignmentPane.byId(id);
        if (next == pane) return true;
        pane = next;
        handBackDeadSlots(player);
        if (session != null) session.onPaneChanged();
        return true;
    }

    /** Anything in a slot that is no longer live goes back to the player. */
    private void handBackDeadSlots(Player player) {
        for (int i = 0; i < OWN_SLOTS; i++) {
            if (!isLive(i) && !own.getItem(i).isEmpty()) giveBack(player, own.removeItemNoUpdate(i));
        }
        broadcastChanges();
    }

    void handBackOfferSlots(Player player) {
        for (int i = OFFER_FIRST; i < OWN_SLOTS; i++) {
            if (!own.getItem(i).isEmpty()) giveBack(player, own.removeItemNoUpdate(i));
        }
        broadcastChanges();
    }

    private static void giveBack(Player player, ItemStack stack) {
        if (stack.isEmpty()) return;
        if (!player.getInventory().add(stack)) player.drop(stack, false);
    }

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (session != null) session.tick();
    }

    @Override
    public boolean stillValid(Player player) {
        if (broker == null) return true;
        return broker.isAlive() && player.canInteractWithEntity(broker, REACH_SLACK);
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (session != null) session.close();
        // However the window closes, it stops holding the trader's backpack open.
        if (broker != null && session != null && player instanceof net.minecraft.server.level.ServerPlayer sp) {
            games.brennan.dungeontrain.trader.broker.ConsignmentScreens.closed(sp, broker, this);
        }
        clearContainer(player, own);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
        ItemStack moving = slot.getItem();
        ItemStack result = moving.copy();
        if (index < OWN_SLOTS) {
            if (!moveItemStackTo(moving, INVENTORY_START, INVENTORY_END, true)) return ItemStack.EMPTY;
        } else if (!moveIntoPane(moving)) {
            return ItemStack.EMPTY;
        }
        if (moving.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return result.getCount() == moving.getCount() ? ItemStack.EMPTY : result;
    }

    private boolean moveIntoPane(ItemStack moving) {
        return switch (pane) {
            case BUY_VIEW, BUY_OFFER -> !paymentLocked() && moveItemStackTo(moving, OFFER_FIRST, OWN_SLOTS, false);
            case SELL_NEW_BARTER -> isBook(moving) && own.getItem(BOOK_SLOT).isEmpty()
                ? moveItemStackTo(moving, BOOK_SLOT, BOOK_SLOT + 1, false)
                : moveItemStackTo(moving, SELL_SLOT, SELL_SLOT + 1, false);
            case SELL_NEW_ASK -> moveItemStackTo(moving, SELL_SLOT, SELL_SLOT + 1, false);
            default -> false;
        };
    }

    /** One of the menu's own slots: live (drawn, clickable, fillable) only in its pane. */
    private final class PaneSlot extends Slot {
        PaneSlot(int index, int x, int y) {
            super(own, index, x, y);
        }

        @Override
        public boolean isActive() {
            return isLive(getContainerSlot());
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            if (!isLive(getContainerSlot()) || notTradable(stack)) return false;
            if (getContainerSlot() >= OFFER_FIRST && paymentLocked()) return false;
            return getContainerSlot() != BOOK_SLOT || isBook(stack);
        }

        @Override
        public void setChanged() {
            super.setChanged();
            if (getContainerSlot() == SELL_SLOT && session != null) session.onSellSlotChanged();
        }
    }
}
