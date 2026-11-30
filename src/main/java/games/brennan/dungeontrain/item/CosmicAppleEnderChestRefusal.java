package games.brennan.dungeontrain.item;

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
 * Spots a click that tries to put a Cosmic Apple in an Ender Chest slot, so the apple can say why it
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

    /** True when {@code key} is one of the apple's lines. */
    public static boolean isMessageKey(String key) {
        return MESSAGE_KEYS.contains(key);
    }

    static boolean wouldPutAppleInEnderChest(AbstractContainerMenu menu, int slotId, int button, ClickType type,
                                             Player player) {
        Slot slot = slotAt(menu, slotId);
        if (slot == null) return false;
        return switch (type) {
            case PICKUP -> isEnderSlot(slot) && isApple(menu.getCarried());
            case QUICK_CRAFT -> AbstractContainerMenu.getQuickcraftHeader(button) == QUICKCRAFT_ADD_SLOT
                    && isEnderSlot(slot) && isApple(menu.getCarried());
            case QUICK_MOVE -> !isEnderSlot(slot) && isApple(slot.getItem()) && hasEnderSlot(menu);
            case SWAP -> isEnderSlot(slot) && isApple(swapSource(player, button));
            default -> false;
        };
    }

    private static Slot slotAt(AbstractContainerMenu menu, int slotId) {
        return slotId >= 0 && slotId < menu.slots.size() ? menu.slots.get(slotId) : null;
    }

    private static boolean isEnderSlot(Slot slot) {
        return slot.container instanceof PlayerEnderChestContainer;
    }

    private static boolean hasEnderSlot(AbstractContainerMenu menu) {
        for (Slot slot : menu.slots) {
            if (isEnderSlot(slot)) return true;
        }
        return false;
    }

    /** The stack a number-key or offhand swap would move into the hovered slot (button 40 = offhand). */
    private static ItemStack swapSource(Player player, int button) {
        return button >= 0 && button < player.getInventory().getContainerSize()
                ? player.getInventory().getItem(button)
                : ItemStack.EMPTY;
    }

    private static boolean isApple(ItemStack stack) {
        return !stack.isEmpty() && CosmicAppleItem.isCosmicApple(stack);
    }
}
