package games.brennan.dungeontrain.tribute;

import games.brennan.dungeontrain.market.MarketSave;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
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
 * back. {@link Mode#DEPOSIT} only lets items in (while alive, where only tribute vaults pay out; and on a
 * death visit, where what is taken out would be cleared when the visit ends); {@link Mode#LOOK} lets nothing
 * move (the drops it would copy are still out there).</p>
 */
public final class TributeChestMenu extends ChestMenu {

    /** What the owner may do with their chest here. */
    public enum Mode { FULL, DEPOSIT, LOOK }

    /**
     * The menu each player has open on their chest, by {@code uuid|key}: a hopper filling the chest
     * ({@link TributeChestHopperInput}) writes into the open copy, so the menu's next save can't undo it.
     */
    private static final Map<String, TributeChestMenu> OPEN = new ConcurrentHashMap<>();

    private final Mode mode;
    private final BlockPos pos;
    private final Container chest;
    private String openKey = "";

    private TributeChestMenu(int id, Inventory inventory, Container chest, Mode mode, BlockPos pos) {
        super(MenuType.GENERIC_9x3, id, inventory, chest, 3);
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
    Container chest() {
        return chest;
    }

    /**
     * Store the chest now: a hopper put something in. The player's inventory didn't change, so unlike a
     * click this doesn't save the player too.
     */
    void storeNow() {
        storeChest.run();
    }

    /** The menu for {@code player}'s chest under {@code key}, saving to it as it changes. */
    public static TributeChestMenu open(int id, ServerPlayer player, String key, Mode mode, BlockPos pos) {
        TributeChestContents contents = TributeChests.load(player.getUUID(), key, player.registryAccess());
        SimpleContainer chest = new SimpleContainer(TributeChestStore.SIZE);
        for (int slot = 0; slot < TributeChestStore.SIZE; slot++) chest.setItem(slot, contents.get(slot).copy());
        TributeChestMenu menu = new TributeChestMenu(id, player.getInventory(), chest, mode, pos);
        menu.storeChest = () -> {
            for (int slot = 0; slot < TributeChestStore.SIZE; slot++) contents.set(slot, chest.getItem(slot).copy());
            TributeChests.save(player.getUUID(), key, contents, player.registryAccess());
        };
        menu.saver = closing -> save(TributeRoomVisitSessions.isVisiting(player.getUUID()), closing,
            () -> MarketSave.now(player), menu.storeChest);
        chest.addListener(changed -> menu.dirty = true);
        menu.openKey = openKey(player.getUUID(), key);
        OPEN.put(menu.openKey, menu);
        return menu;
    }

    /** Takes whether the menu is closing; answers whether the chest was stored. */
    private Predicate<Boolean> saver = closing -> true;
    private Runnable storeChest = () -> {};
    private boolean dirty;

    /** Write a click's changes once, when it is done. */
    private void flush(boolean closing) {
        if (dirty) dirty = !saver.test(closing);
    }

    /**
     * Save the player and store the chest. The player goes first: alive, items only ever go in, so the
     * inventory on disk has to be without them before the chest holds them. If it can't be saved the chest
     * waits for the next click, or is stored anyway as the menu closes. On a visit the record that the player
     * save writes must find the chest stored, so there it is the other way round. Pure ordering seam.
     */
    static boolean save(boolean visiting, boolean closing, BooleanSupplier player, Runnable chest) {
        if (visiting) {
            chest.run();
            player.getAsBoolean();
            return true;
        }
        if (!player.getAsBoolean() && !closing) return false;
        chest.run();
        return true;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        flush(true);
        OPEN.remove(openKey, this);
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
        if (!allowed(slotId, button, clickType)) {
            sendAllDataToRemote();
            return;
        }
        super.clicked(slotId, button, clickType, player);
        flush(false);
    }

    private boolean allowed(int slotId, int button, ClickType clickType) {
        if (mode == Mode.FULL) return true;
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
        return super.quickMoveStack(player, index);
    }
}
