package games.brennan.dungeontrain.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.photo.album.TributePhotos;
import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.net.TributeChestAvailabilityPacket;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.portal.tribute.TributeVisitCheckpoints;
import games.brennan.dungeontrain.registry.ModBlocks;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.world.OwnerSave;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import games.brennan.dungeontrain.item.CosmicAppleEnderChestRefusal;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * The Tribute Chest's screen: vanilla's 3-row chest ({@link MenuType#GENERIC_9x3}, so the client needs no
 * screen of its own) over the owner's stored chest, saved after every change.
 *
 * <p>{@link Mode} limits it, server side: the client may draw a move for a moment before the server puts it
 * back. {@link Mode#RUN} (while alive) lets items in, and back out only as many as went in this run
 * ({@link TributeRunLedger}): the rest is for tribute vaults to pay out. {@link Mode#DEPOSIT} only lets items in
 * (on a death visit, where what is taken out would be cleared when the visit ends); {@link Mode#LOOK} lets
 * nothing move (the drops it would copy are still out there).</p>
 */
public final class TributeChestMenu extends ChestMenu {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** What the owner may do with their chest here. */
    public enum Mode { FULL, RUN, DEPOSIT, LOOK }

    /**
     * The menu each player has open on their chest, by {@code uuid|key}: a hopper filling the chest
     * ({@link TributeChestHopperInput}) writes into the open copy, so the menu's next save can't undo it.
     */
    private static final Map<String, TributeChestMenu> OPEN = new ConcurrentHashMap<>();

    private final Mode mode;
    private final BlockPos pos;
    private final Container chest;
    private String openKey = "";
    /** What may be taken back; only in {@link Mode#RUN}. */
    @Nullable
    private TributeRunLedger ledger;
    /** The chest as it was last stored. */
    private List<ItemStack> stored = List.of();

    /** Who has the chest open: told what carriage each item comes out of a vault without a key. */
    private final Player viewer;
    /** The chest's items when {@link #availability} was last worked out, and what was sent for them. */
    private ItemStack[] availabilityFor = new ItemStack[0];
    private int[] availability;

    private TributeChestMenu(int id, Inventory inventory, Container chest, Mode mode, BlockPos pos) {
        super(MenuType.GENERIC_9x3, id, inventory, chest, 3);
        this.viewer = inventory.player;
        this.mode = mode;
        this.pos = pos.immutable();
        this.chest = chest;
    }

    /** The open menu on {@code player}'s chest under {@code key}, if any. */
    @Nullable
    static TributeChestMenu openOn(UUID player, String key) {
        return OPEN.get(openKey(player, key));
    }

    private static String openKey(UUID player, String key) {
        return player + "|" + key;
    }

    /** The live chest this menu shows. */
    public Container chest() {
        return chest;
    }

    /**
     * A hopper put something in: it counts as in the chest from now on, and is written with the next save
     * ({@link TributeChests#hold}). False while the chest can't be written.
     */
    boolean holdNow() {
        return holdChest.getAsBoolean();
    }

    /** Whether the chest holds something that is not stored yet. */
    public boolean changed() {
        return dirty;
    }

    /**
     * Another screen shows this chest's slots ({@code tribute.stash.TributeStashMenu}): store what it changed.
     * Answers whether something was stored; what could not be written stays {@link #changed}.
     */
    public boolean storeIfChanged() {
        if (!dirty) return false;
        dirty = !storeChest.getAsBoolean();
        return !dirty;
    }

    /**
     * The menu for {@code player}'s chest under {@code key}, saving to it as it changes. {@code contents} is
     * the chest as {@link TributeChests#tryLoad} read it: the caller checks that it could be read at all.
     */
    public static TributeChestMenu open(int id, ServerPlayer player, String key, Mode mode, BlockPos pos,
                                        TributeChestContents contents) {
        // The chest is read and nothing has moved: a visit's record that could not read it earlier knows it now.
        TributeVisitCheckpoints.tributeChestRead(player);
        settlePhotos(player, key, contents);
        SimpleContainer chest = new SimpleContainer(TributeChestStore.SIZE);
        for (int slot = 0; slot < TributeChestStore.SIZE; slot++) chest.setItem(slot, contents.get(slot).copy());
        TributeChestMenu menu = new TributeChestMenu(id, player.getInventory(), chest, mode, pos);
        menu.stored = TributeRunLedger.contents(chest);
        menu.storeChest = () -> {
            List<ItemStack> now = TributeRunLedger.contents(chest);
            if (!store(player, key, contents, now)) return false;
            menu.stored = now;
            return true;
        };
        menu.holdChest = () -> {
            List<ItemStack> now = TributeRunLedger.contents(chest);
            store(contents, now);
            if (!TributeChests.hold(player.getUUID(), key, contents, player.registryAccess())) return false;
            menu.stored = now;
            return true;
        };
        menu.oweChest = () -> store(contents, TributeRunLedger.contents(chest))
            && TributeChests.owe(player.getUUID(), key, contents, player.registryAccess());
        menu.saver = closing -> save(TributeRoomVisitSessions.isVisiting(player.getUUID()), closing,
            () -> MarketSave.now(player), menu.storeChest);
        if (mode == Mode.RUN) menu.startRun(player, key, contents);
        chest.addListener(changed -> menu.dirty = true);
        menu.openKey = openKey(player.getUUID(), key);
        OPEN.put(menu.openKey, menu);
        return menu;
    }

    /**
     * Give every photo in the chest, in this run's count of what may come back out, and on the player its
     * kept picture ({@link TributePhotos}). All three together: a photo is told apart by the picture it
     * points at, so settling only some would leave one put in this run stuck in the chest. Stored at once
     * when something changed: a photo whose picture was only just found again must not lose it to the next world.
     */
    private static void settlePhotos(ServerPlayer player, String key, TributeChestContents contents) {
        boolean changed = false;
        for (int slot = 0; slot < TributeChestStore.SIZE; slot++) {
            ItemStack stack = contents.get(slot);
            ItemStack settled = TributePhotos.settle(player.getServer(), stack);
            if (settled == stack) continue;
            contents.set(slot, settled);
            changed = true;
        }
        TributePhotos.settleInventory(player);
        TributeRunDeposits deposits = player.getData(ModDataAttachments.TRIBUTE_RUN_DEPOSITS.get());
        TributeRunDeposits settled = deposits.mapped(key, stack -> TributePhotos.settle(player.getServer(), stack));
        if (settled != deposits) player.setData(ModDataAttachments.TRIBUTE_RUN_DEPOSITS.get(), settled);
        if (changed) TributeChests.save(player.getUUID(), key, contents, player.registryAccess());
    }

    /** Let this run's own items back out: the slots give no more than that, and the saves keep count. */
    private void startRun(ServerPlayer player, String key, TributeChestContents contents) {
        stored = TributeRunLedger.contents(chest);
        ledger = new TributeRunLedger(player.getData(ModDataAttachments.TRIBUTE_RUN_DEPOSITS.get()).under(key), stored);
        for (int i = 0; i < TributeChestStore.SIZE; i++) {
            Slot plain = slots.get(i);
            RunSlot slot = new RunSlot(chest, i, plain.x, plain.y);
            slot.index = plain.index;
            slots.set(i, slot);
        }
        saver = closing -> saveRun(player, key, contents, closing);
        forgetUnstored = () -> player.setData(ModDataAttachments.TRIBUTE_RUN_DEPOSITS.get(),
            player.getData(ModDataAttachments.TRIBUTE_RUN_DEPOSITS.get()).with(key, ledger.entries(stored)));
    }

    private boolean saveRun(ServerPlayer player, String key, TributeChestContents contents, boolean closing) {
        List<ItemStack> now = TributeRunLedger.contents(chest);
        boolean took = TributeRunLedger.tookAny(stored, now);
        // No save holds the cursor: until what was taken is put down, the stored chest keeps it.
        if (took && !closing && !getCarried().isEmpty()) return false;
        player.setData(ModDataAttachments.TRIBUTE_RUN_DEPOSITS.get(),
            player.getData(ModDataAttachments.TRIBUTE_RUN_DEPOSITS.get()).with(key, ledger.entries(now)));
        boolean done = saveRun(took, closing,
            () -> store(player, key, contents, TributeRunLedger.withoutTaken(stored, now)),
            // After the logout save only the chest is left to write.
            () -> player.hasDisconnected() || MarketSave.now(player),
            () -> store(player, key, contents, now));
        if (done) stored = now;
        return done;
    }

    private static boolean store(ServerPlayer player, String key, TributeChestContents contents, List<ItemStack> items) {
        return store(contents, items) && TributeChests.save(player.getUUID(), key, contents, player.registryAccess());
    }

    /** Make {@code contents} hold {@code items}. Always true. */
    private static boolean store(TributeChestContents contents, List<ItemStack> items) {
        for (int slot = 0; slot < TributeChestStore.SIZE; slot++) contents.set(slot, items.get(slot).copy());
        return true;
    }

    /**
     * {@link #save} for a run, where items also come out. What came out leaves the stored chest before the
     * player is saved holding it, and what went in is stored only after the player is saved without it, so a
     * crash at any point can't leave an item in both. Closing, the chest is stored whatever failed. Pure
     * ordering seam.
     */
    static boolean saveRun(boolean took, boolean closing, BooleanSupplier removals, BooleanSupplier player,
                           BooleanSupplier chest) {
        if (OwnerSave.inOrder(() -> !took || removals.getAsBoolean(), player, chest)) return true;
        return closing && chest.getAsBoolean();
    }

    /** How many of {@code item} may leave the chest now, in {@link Mode#RUN}. */
    private int allowance(ItemStack item) {
        return ledger == null ? 0 : ledger.allowance(item, TributeRunLedger.contents(chest));
    }

    /** A chest slot in {@link Mode#RUN}: gives no more than this run put in, however much is asked for. */
    private final class RunSlot extends Slot {
        RunSlot(Container container, int slot, int x, int y) {
            super(container, slot, x, y);
        }

        @Override
        public ItemStack remove(int amount) {
            return super.remove(Math.min(amount, allowance(getItem())));
        }
    }

    /** Takes whether the menu is closing; answers whether the chest was stored. */
    private Predicate<Boolean> saver = closing -> true;
    /** Answers whether the chest reached disk. */
    private BooleanSupplier storeChest = () -> true;
    /** Has the chest as it stands wait for the next save; answers whether it may. */
    private BooleanSupplier holdChest = () -> true;
    /** Keeps the chest as it stands to be stored later ({@link TributeChests#owe}); answers whether that was written. */
    private BooleanSupplier oweChest = () -> false;
    /** In {@link Mode#RUN}: count this run's deposits by the chest as it was last stored. */
    private Runnable forgetUnstored = () -> {};
    private boolean dirty;

    /** Write a click's changes once, when it is done. */
    private void flush(boolean closing) {
        if (dirty) dirty = !saver.test(closing);
    }

    /**
     * Save the player and store the chest. The player goes first: alive, items only ever go in, so the
     * inventory on disk has to be without them before the chest holds them. If it can't be saved the chest
     * waits for the next click, or is stored anyway as the menu closes. On a visit the record that the player
     * save writes must find the chest stored, so there it is the other way round. False when the chest was not
     * written: nothing may count as kept that is not on disk. Pure ordering seam.
     */
    static boolean save(boolean visiting, boolean closing, BooleanSupplier player, BooleanSupplier chest) {
        if (visiting) {
            if (!chest.getAsBoolean()) return false;
            player.getAsBoolean();
            return true;
        }
        if (!player.getAsBoolean() && !closing) return false;
        return chest.getAsBoolean();
    }

    @Override
    public void removed(Player player) {
        if (ledger != null && player instanceof ServerPlayer sp && sp.hasDisconnected()) putBackHeld();
        super.removed(player);
        flush(true);
        if (dirty && player instanceof ServerPlayer sp) {
            dirty = !closeUnstored(oweChest, () -> handBackUnstored(sp));
            if (!dirty) LOGGER.warn("[DungeonTrain] Tribute Chest of {} could not be written as it closed: kept to be stored when its file can be written",
                sp.getName().getString());
        }
        OPEN.remove(openKey, this);
    }

    /**
     * The chest closed without reaching disk. First {@code owe}: the whole chest as it stands is kept for later,
     * which is right for what went in and what came out, whoever is still here. Only when that fails too is what
     * went in handed back. True when the chest was kept. Pure ordering seam.
     */
    static boolean closeUnstored(BooleanSupplier owe, Runnable handBack) {
        if (owe.getAsBoolean()) return true;
        handBack.run();
        return false;
    }

    /**
     * Closed, and the chest could not be written or kept for later: what went in since it was last stored is in no file. Back to
     * the player while they are here to take it; the stored chest never had it, so it can't end up in both.
     */
    private void handBackUnstored(ServerPlayer player) {
        List<ItemStack> unstored = added(stored, TributeRunLedger.contents(chest));
        if (unstored.isEmpty()) return;
        boolean here = player.isAlive() && !player.hasDisconnected();
        LOGGER.error("[DungeonTrain] Tribute Chest of {} could not be written as it closed: {} stack(s) put in were {}",
            player.getName().getString(), unstored.size(), here ? "handed back" : "not kept");
        if (!here) return;
        for (ItemStack stack : unstored) player.getInventory().placeItemBackInInventory(stack);
        // Handed back, so not something this run put in and may take out again.
        forgetUnstored.run();
    }

    /** What {@code now} holds beyond {@code stored}, one stack per kind of item. */
    static List<ItemStack> added(List<ItemStack> stored, List<ItemStack> now) {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack stack : now) {
            if (stack.isEmpty() || out.stream().anyMatch(o -> ItemStack.isSameItemSameComponents(o, stack))) continue;
            int more = TributeRunLedger.taken(stack, now, stored);
            if (more > 0) out.add(stack.copyWithCount(more));
        }
        return out;
    }

    /** Disconnected with something just taken still on the cursor: back in the chest, not dropped on the floor. */
    private void putBackHeld() {
        ItemStack held = getCarried();
        if (held.isEmpty()) return;
        int back = Math.min(held.getCount(), TributeRunLedger.taken(held, stored, TributeRunLedger.contents(chest)));
        if (back <= 0) return;
        ItemStack returning = held.copyWithCount(back);
        moveItemStackTo(returning, 0, TributeChestStore.SIZE, false);
        setCarried(held.copyWithCount(held.getCount() - back + returning.getCount()));
    }

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        sendAvailability();
    }

    /**
     * Tell the viewer, for each item, the first carriage whose Tribute Vault pays it without a key
     * ({@link TributeVaultPayout#keylessCarriage}), when the chest's items changed since last time.
     */
    private void sendAvailability() {
        if (!(viewer instanceof ServerPlayer sp)) return;
        int size = chest.getContainerSize();
        if (!itemsChanged(size)) return;
        int[] carriages = new int[size];
        for (int i = 0; i < size; i++) {
            ItemStack stack = availabilityFor[i];
            carriages[i] = stack.isEmpty() ? 0 : TributeVaultPayout.keylessCarriage(TributeChests.unitValue(stack));
        }
        if (Arrays.equals(carriages, availability)) return;
        availability = carriages;
        PacketDistributor.sendToPlayer(sp, new TributeChestAvailabilityPacket(containerId, carriages));
    }

    /** Whether the chest holds other items than last time; if so, remembers the new ones. */
    private boolean itemsChanged(int size) {
        boolean changed = availabilityFor.length != size;
        if (!changed) {
            for (int i = 0; i < size && !changed; i++) changed = !ItemStack.matches(availabilityFor[i], chest.getItem(i));
        }
        if (!changed) return false;
        ItemStack[] now = new ItemStack[size];
        for (int i = 0; i < size; i++) now[i] = chest.getItem(i).copy();
        availabilityFor = now;
        return true;
    }

    /** Open only while the chest still stands and is in reach, as a vanilla chest's menu is. */
    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockState(pos).is(ModBlocks.TRIBUTE_CHEST.get())
            && player.canInteractWithBlock(pos, REACH_SLACK);
    }

    /** Vanilla's container reach slack ({@code Container.stillValidBlock}). */
    private static final double REACH_SLACK = 4.0;

    private boolean isChestSlot(int slotId) {
        return slotId >= 0 && slotId < TributeChestStore.SIZE;
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        // A Cosmic Apple never goes in, in any mode: the chest outlives the run, and apples don't.
        if (!allowed(slotId, button, clickType)
                || CosmicAppleEnderChestRefusal.refusesApple(this, slotId, button, clickType, player, s -> s.container == chest)) {
            sendAllDataToRemote();
            return;
        }
        super.clicked(slotId, button, clickType, player);
        flush(false);
    }

    private boolean allowed(int slotId, int button, ClickType clickType) {
        if (mode == Mode.FULL) return true;
        if (mode == Mode.RUN && isChestSlot(slotId)) {
            ItemStack inSlot = getSlot(slotId).getItem();
            return TributeRunLedger.allows(clickType, inSlot, getCarried(), allowance(inSlot));
        }
        // Collecting a stack onto the cursor pulls from the chest too.
        if (clickType == ClickType.PICKUP_ALL) return false;
        if (mode == Mode.LOOK) {
            return !isChestSlot(slotId) && clickType != ClickType.QUICK_MOVE && clickType != ClickType.QUICK_CRAFT;
        }
        // Deposit: into the chest from the inventory, never out of it.
        if (!isChestSlot(slotId)) return true;
        if (clickType == ClickType.QUICK_CRAFT) return true; // a drag only ever places
        if (clickType != ClickType.PICKUP) return false;
        ItemStack carried = getCarried();
        ItemStack inSlot = getSlot(slotId).getItem();
        if (carried.isEmpty()) return false;
        return inSlot.isEmpty() || ItemStack.isSameItemSameComponents(carried, inSlot);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (mode == Mode.LOOK) return ItemStack.EMPTY;
        if (mode == Mode.DEPOSIT && isChestSlot(index)) return ItemStack.EMPTY;
        if (mode == Mode.RUN && isChestSlot(index)) return quickMoveOwn(player, index);
        return super.quickMoveStack(player, index);
    }

    /** Shift-click out of the chest in {@link Mode#RUN}: only this run's part of the stack is there to move. */
    private ItemStack quickMoveOwn(Player player, int index) {
        Slot slot = getSlot(index);
        ItemStack all = slot.getItem().copy();
        int own = Math.min(all.getCount(), allowance(all));
        if (own <= 0) return ItemStack.EMPTY;
        int kept = all.getCount() - own;
        slot.set(all.copyWithCount(own));
        super.quickMoveStack(player, index);
        int left = slot.getItem().getCount() + kept;
        slot.set(left == 0 ? ItemStack.EMPTY : all.copyWithCount(left));
        // Done in one go: vanilla's quick-move loop must not call again for the rest.
        return ItemStack.EMPTY;
    }
}
