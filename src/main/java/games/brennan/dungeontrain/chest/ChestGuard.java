package games.brennan.dungeontrain.chest;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.compat.BackpackContents;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps a ranked Ender Chest changing only through its own screen or {@link ChestWrites}. It holds a copy of
 * each player's chest as they or we last left it, and puts back anything else that changed it.
 *
 * <p>With the screen closed the chest must match the copy. With it open, a change made by a click is the
 * player's own; one made outside a click (a sorting mod's packet) is too, as long as what went in was the
 * player's a moment before ({@link ChestDiff#repairOpen}).</p>
 *
 * <p>Never marks a player and never says anything to them: an undo is kept ({@link ChestUndone}) and
 * reported ({@link ChestReports}), and the relay can turn undoing off. Holds nothing for Free Play and perk
 * Test chests. Server thread only.</p>
 */
public final class ChestGuard {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String UNGUARDED_MODE = GameType.CREATIVE.getSerializedName();

    /** One player's chest as it should be. */
    private static final class Held {
        final String slot;
        List<ItemStack> copy;
        /** The menu showing this chest, and everything else the player had to hand as it was last looked at. */
        AbstractContainerMenu open;
        List<ItemStack> toHand = List.of();
        /** One of our own writers, or the player's click, is at work. */
        boolean writing;
        /** They are logging out: gone after the save that follows. */
        boolean leaving;

        Held(String slot, List<ItemStack> copy) {
            this.slot = slot;
            this.copy = copy;
        }
    }

    private static final Map<UUID, Held> HELD = new ConcurrentHashMap<>();

    private ChestGuard() {}

    // ---- lifecycle ---------------------------------------------------------------------------------

    /** {@code player}'s live chest was just put in place for game mode {@code mode}: that is how it should be. */
    static void rebase(ServerPlayer player, GameType mode) {
        String slot = EnderChestLockBridge.slotKey(player, mode);
        if (!guards(player, slot)) {
            HELD.remove(player.getUUID());
            return;
        }
        Held h = new Held(slot, stacks(player));
        Held was = HELD.put(player.getUUID(), h);
        if (was != null && was.open == player.containerMenu) look(player, h, was.open);
    }

    private static boolean guards(ServerPlayer player, String slot) {
        return EnderChestLockBridge.isActive() && !(player instanceof FakePlayer)
            && !EnderChestLockBridge.usesFreePlayChest(player) && !games.brennan.dungeontrain.cheat.OffRecordWorld.isApart()
            && isRanked(slot);
    }

    /** Whether {@code slot} is one a ranked run uses. */
    public static boolean isRanked(String slot) {
        return !slot.equals(UNGUARDED_MODE) && !slot.startsWith(UNGUARDED_MODE + "|")
            && !slot.endsWith("|" + PerksGate.TEST_PROFILE);
    }

    /** The slot {@code player}'s guarded chest stands for; null when nothing is guarded. */
    static String slotOf(ServerPlayer player) {
        Held h = HELD.get(player.getUUID());
        return h == null ? null : h.slot;
    }

    static void leaving(ServerPlayer player) {
        Held h = HELD.get(player.getUUID());
        if (h != null) h.leaving = true;
    }

    static void saved(ServerPlayer player) {
        HELD.computeIfPresent(player.getUUID(), (id, h) -> h.leaving ? null : h);
    }

    static void forget(UUID player) {
        HELD.remove(player);
    }

    static void clear() {
        HELD.clear();
    }

    // ---- our own writers and the player's clicks ---------------------------------------------------

    /** Start a change that is meant. False when one is already under way, or nothing is guarded. */
    static boolean begin(ServerPlayer player, String why) {
        Held h = HELD.get(player.getUUID());
        if (h == null || h.writing) return false;
        verify(player, why);
        h.writing = true;
        return true;
    }

    /** The change {@link #begin} answered true for is done: the chest is right as it is now. */
    static void end(ServerPlayer player) {
        Held h = HELD.get(player.getUUID());
        if (h == null) return;
        h.writing = false;
        accept(player, h);
    }

    /**
     * Run {@code click}, the game handling a click of {@code player}'s. Whatever it does to the chest is theirs
     * when the chest's screen is open; in any other screen the chest still may not change.
     */
    public static void click(ServerPlayer player, Runnable click) {
        Held h = HELD.get(player.getUUID());
        if (h == null || h.writing) {
            click.run();
            return;
        }
        verify(player, "click");
        if (h.open == null) {
            click.run();
            verify(player, "click elsewhere");
            return;
        }
        h.writing = true;
        try {
            click.run();
        } finally {
            end(player);
        }
    }

    private static void accept(ServerPlayer player, Held h) {
        h.copy = stacks(player);
        if (h.open != null) h.toHand = toHand(player, h.open);
    }

    // ---- the check ---------------------------------------------------------------------------------

    /** Every tick for a chest being looked at, once a second for the rest. */
    static void tick(ServerPlayer player, boolean everySecond) {
        Held h = HELD.get(player.getUUID());
        if (h == null) return;
        if (everySecond || h.open != null || player.containerMenu != player.inventoryMenu) verify(player, "tick");
    }

    /** Put {@code player}'s chest right if something other than its screen or our own code changed it. */
    public static void verify(ServerPlayer player, String why) {
        Held h = HELD.get(player.getUUID());
        if (h == null || h.writing) return;
        try {
            if (h.open != null) {
                verifyOpen(player, h, why);
                if (h.open == player.containerMenu) return;
                h.open = null;
                h.toHand = List.of();
            }
            verifyClosed(player, h, why);
            if (shows(player.containerMenu, player)) look(player, h, player.containerMenu);
        } catch (RuntimeException e) {
            // Never in the way of play or of a save.
            LOGGER.error("[DungeonTrain] Ender Chest check of {} failed", player.getGameProfile().getName(), e);
        }
    }

    private static void verifyClosed(ServerPlayer player, Held h, String why) {
        List<ItemStack> live = live(player);
        if (ItemStack.listMatches(h.copy, live)) return;
        List<ChestDiff.Placed> added = ChestDiff.differing(live, h.copy), removed = ChestDiff.differing(h.copy, live);
        if (undo(player, h, why, added, removed)) put(player, h.copy);
        else h.copy = ChestDiff.copies(live);
    }

    private static void verifyOpen(ServerPlayer player, Held h, String why) {
        List<ItemStack> live = live(player);
        List<ItemStack> now = toHand(player, h.open);
        if (!ItemStack.listMatches(h.copy, live)) {
            ChestDiff.Repair r = ChestDiff.repairOpen(h.copy, live, h.toHand, now);
            if (!r.isClean() && undo(player, h, why + ", open", r.stripped(), r.restored())) put(player, r.chest());
            h.copy = stacks(player);
        }
        h.toHand = now;
    }

    /** Record a change that was not meant. True when it is to be undone, false when only reported. */
    private static boolean undo(ServerPlayer player, Held h, String why, List<ChestDiff.Placed> added, List<ChestDiff.Placed> removed) {
        boolean undo = !ChestReports.reportOnly(player.getUUID());
        if (ChestReports.changed(player, h.slot, why, undo, added, removed)) {
            LOGGER.info("[DungeonTrain] Ender Chest: {} stack(s) in, {} out of {}'s '{}' chest came from neither its screen nor us ({}); {}",
                added.size(), removed.size(), player.getGameProfile().getName(), h.slot, why, undo ? "put back" : "left");
            if (undo) ChestUndone.keep(player, h.slot, why, added, removed);
        }
        return undo;
    }

    private static void put(ServerPlayer player, List<ItemStack> contents) {
        Container chest = player.getEnderChestInventory();
        for (int i = 0; i < chest.getContainerSize(); i++) {
            ItemStack want = i < contents.size() ? contents.get(i) : ItemStack.EMPTY;
            if (!ItemStack.matches(chest.getItem(i), want)) chest.setItem(i, want.copy());
        }
    }

    // ---- reading -----------------------------------------------------------------------------------

    private static void look(ServerPlayer player, Held h, AbstractContainerMenu menu) {
        h.open = menu;
        h.toHand = toHand(player, menu);
    }

    /** Whether {@code menu} shows {@code player}'s Ender Chest, whichever class it is. */
    private static boolean shows(AbstractContainerMenu menu, ServerPlayer player) {
        if (menu == player.inventoryMenu) return false;
        for (Slot slot : menu.slots) if (slot.container == player.getEnderChestInventory()) return true;
        return false;
    }

    /** Everything {@code player} could put in the chest: inventory, cursor, backpack, and the rest of the menu. */
    private static List<ItemStack> toHand(ServerPlayer player, AbstractContainerMenu menu) {
        List<ItemStack> out = new ArrayList<>(BackpackContents.stacks(player));
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) add(out, player.getInventory().getItem(i));
        add(out, menu.getCarried());
        for (Slot slot : menu.slots) {
            if (slot.container == player.getInventory() || slot.container == player.getEnderChestInventory()
                || slot.container instanceof ResultContainer) continue;
            add(out, slot.getItem());
        }
        return out;
    }

    private static void add(List<ItemStack> into, ItemStack stack) {
        if (!stack.isEmpty()) into.add(stack.copy());
    }

    private static List<ItemStack> live(ServerPlayer player) {
        return player.getEnderChestInventory().getItems();
    }

    private static List<ItemStack> stacks(ServerPlayer player) {
        return ChestDiff.copies(live(player));
    }
}
