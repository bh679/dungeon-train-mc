package games.brennan.dungeontrain.item;

import games.brennan.dungeonperks.perks.item.CosmicAppleHoldings;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Spots a click that tries to put a Cosmic Apple (or a box or bundle holding one) in an Ender Chest slot, so the apple can say why it
 * won't go in. The refusal itself is {@code EnderChestSlotCosmicAppleMixin}; this only reads the click
 * (from {@code CosmicAppleEnderChestRefusalMixin}). It runs on the server: on the client an Ender Chest
 * menu's slots hold a plain container, so only the server can tell they are the Ender Chest. The line goes
 * out as an action-bar message, and {@code client.CosmicAppleRefusalNotice} moves it onto the open chest
 * screen, where it can be read (the action bar sits under the screen's dark backdrop).
 */
public final class CosmicAppleEnderChestRefusal {

    /** The lines, picked at random. */
    public static final List<String> MESSAGE_KEYS = List.of(
            "message.dungeontrain.cosmic_apple.ender_chest.1",
            "message.dungeontrain.cosmic_apple.ender_chest.2",
            "message.dungeontrain.cosmic_apple.ender_chest.3");

    /** {@code QUICK_CRAFT} header for "add this slot to the drag" ({@link AbstractContainerMenu#getQuickcraftHeader}). */
    private static final int QUICKCRAFT_ADD_SLOT = 1;

    private CosmicAppleEnderChestRefusal() {}

    /** Called at the head of every menu click; on the server, says a line if it tries to put an apple in an Ender Chest slot. */
    public static void onClick(AbstractContainerMenu menu, int slotId, int button, ClickType type, Player player) {
        if (!(player instanceof ServerPlayer sp)) return;
        if (wouldPutAppleInEnderChest(menu, slotId, button, type, player)) {
            String key = MESSAGE_KEYS.get(sp.getRandom().nextInt(MESSAGE_KEYS.size()));
            sp.displayClientMessage(Component.translatable(key), true);
        }
    }

    /** The lines that fit any box, not only an Ender Chest: what a Tribute Chest says. */
    static final List<String> ANY_BOX_KEYS = MESSAGE_KEYS.subList(0, 2);

    /**
     * Whether the click tries to put a Cosmic Apple (or a box or bundle holding one) into a slot {@code into} accepts,
     * placed there or pushed into a box already in one; if so, says one of {@link #ANY_BOX_KEYS} and the caller
     * refuses the click. Server only: false on the client. For the Tribute Chest ({@code tribute.TributeChestMenu}).
     */
    public static boolean refusesApple(AbstractContainerMenu menu, int slotId, int button, ClickType type, Player player,
                                       java.util.function.Predicate<Slot> into) {
        if (!(player instanceof ServerPlayer sp)) return false;
        if (!wouldPutAppleIn(menu, slotId, button, type, player, into) && !stuffs(menu, slotId, type, into)) return false;
        sp.displayClientMessage(Component.translatable(ANY_BOX_KEYS.get(sp.getRandom().nextInt(ANY_BOX_KEYS.size()))), true);
        return true;
    }

    /** The apple's line for somewhere that is no box at all: a pedestal ({@code TributeRoomGuard}). */
    public static void say(ServerPlayer player) {
        player.displayClientMessage(Component.translatable(MESSAGE_KEYS.get(1)), true);
    }

    /** True when {@code key} is one of the apple's lines. */
    public static boolean isMessageKey(String key) {
        return MESSAGE_KEYS.contains(key);
    }

    static boolean wouldPutAppleInEnderChest(AbstractContainerMenu menu, int slotId, int button, ClickType type,
                                             Player player) {
        return wouldPutAppleIn(menu, slotId, button, type, player, CosmicAppleEnderChestRefusal::isEnderSlot);
    }

    /**
     * True when the click tries to put a Cosmic Apple (or a box or bundle holding one) into a slot that
     * {@code into} accepts: placed, dragged, shift-clicked or number-key swapped there. Shared with
     * {@link CosmicAppleDriftNotice}.
     */
    static boolean wouldPutAppleIn(AbstractContainerMenu menu, int slotId, int button, ClickType type,
                                   Player player, java.util.function.Predicate<Slot> into) {
        Slot slot = slotAt(menu, slotId);
        if (slot == null) return false;
        return switch (type) {
            case PICKUP -> into.test(slot) && isApple(menu.getCarried())
                    && !ItemStack.isSameItemSameComponents(menu.getCarried(), slot.getItem());
            case QUICK_CRAFT -> AbstractContainerMenu.getQuickcraftHeader(button) == QUICKCRAFT_ADD_SLOT
                    && into.test(slot) && isApple(menu.getCarried());
            case QUICK_MOVE -> !into.test(slot) && isApple(slot.getItem()) && menu.slots.stream().anyMatch(into);
            case SWAP -> into.test(slot) && isApple(swapSource(player, button));
            default -> false;
        };
    }

    /**
     * True when a plain click would push a carried apple (or a box or bundle holding one) into a
     * container already sitting in an Ender Chest slot. A bundle takes what is clicked onto it through
     * {@link ItemStack#overrideOtherStackedOnMe}, which never asks {@link Slot#mayPlace}, so the click is
     * cancelled instead. Only clicks onto a container are touched; clicking an apple onto a matching stack
     * still picks that stack up (taking out is fine). Server side only: on the client the Ender Chest's slots
     * hold a plain container, and the server's slot sync puts back anything the client showed going in.
     */
    public static boolean blocksStuffing(AbstractContainerMenu menu, int slotId, ClickType type) {
        return stuffs(menu, slotId, type, CosmicAppleEnderChestRefusal::isEnderSlot);
    }

    /** {@link #blocksStuffing} for any slot {@code into} accepts. */
    static boolean stuffs(AbstractContainerMenu menu, int slotId, ClickType type, java.util.function.Predicate<Slot> into) {
        if (type != ClickType.PICKUP) return false;
        Slot slot = slotAt(menu, slotId);
        if (slot == null || !into.test(slot) || !CosmicAppleHoldings.isContainer(slot.getItem())) return false;
        ItemStack carried = menu.getCarried();
        return isApple(carried) && !ItemStack.isSameItemSameComponents(carried, slot.getItem());
    }

    private static Slot slotAt(AbstractContainerMenu menu, int slotId) {
        return slotId >= 0 && slotId < menu.slots.size() ? menu.slots.get(slotId) : null;
    }

    private static boolean isEnderSlot(Slot slot) {
        return slot.container instanceof PlayerEnderChestContainer;
    }

    /** The stack a number-key or offhand swap would move into the hovered slot (button 40 = offhand). */
    private static ItemStack swapSource(Player player, int button) {
        return button >= 0 && button < player.getInventory().getContainerSize()
                ? player.getInventory().getItem(button)
                : ItemStack.EMPTY;
    }

    /** A Cosmic Apple, or anything holding one ({@link CosmicAppleHoldings}). */
    private static boolean isApple(ItemStack stack) {
        return !stack.isEmpty() && CosmicAppleHoldings.holdsApple(stack);
    }
}
