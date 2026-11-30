package games.brennan.dungeontrain.item;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tells a player, on the action bar, why a Cosmic Apple won't go into their Ender Chest. The refusal
 * itself is {@code EnderChestSlotCosmicAppleMixin}; this only reads the attempted click (from
 * {@code CosmicAppleEnderChestRefusalMixin}) and says one of three lines, at most once a second, so a
 * drag across a row or repeated clicking shows one message rather than a flicker.
 */
public final class CosmicAppleEnderChestRefusal {

    /** The lines, picked at random. */
    public static final List<String> MESSAGE_KEYS = List.of(
            "message.dungeontrain.cosmic_apple.ender_chest.1",
            "message.dungeontrain.cosmic_apple.ender_chest.2",
            "message.dungeontrain.cosmic_apple.ender_chest.3");

    /** Ticks between two messages to the same player. */
    public static final long COOLDOWN_TICKS = 20L;

    /** {@code QUICK_CRAFT} header for "add this slot to the drag" ({@link AbstractContainerMenu#getQuickcraftHeader}). */
    private static final int QUICKCRAFT_ADD_SLOT = 1;

    private static final Map<UUID, Long> LAST_SHOWN = new ConcurrentHashMap<>();

    private CosmicAppleEnderChestRefusal() {}

    /** Called at the head of every server-side menu click; says a line if it tries to put an apple in an Ender Chest slot. */
    public static void onClick(AbstractContainerMenu menu, int slotId, int button, ClickType type, ServerPlayer player) {
        if (wouldPutAppleInEnderChest(menu, slotId, button, type, player)) {
            tell(player);
        }
    }

    static boolean wouldPutAppleInEnderChest(AbstractContainerMenu menu, int slotId, int button, ClickType type,
                                             ServerPlayer player) {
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

    /** True when {@code nowTick} is at least {@link #COOLDOWN_TICKS} past {@code lastTick} (or nothing was shown yet). */
    static boolean cooledDown(Long lastTick, long nowTick) {
        return lastTick == null || nowTick - lastTick >= COOLDOWN_TICKS || nowTick < lastTick;
    }

    private static void tell(ServerPlayer player) {
        long now = player.serverLevel().getGameTime();
        UUID id = player.getUUID();
        if (!cooledDown(LAST_SHOWN.get(id), now)) return;
        LAST_SHOWN.put(id, now);
        String key = MESSAGE_KEYS.get(player.getRandom().nextInt(MESSAGE_KEYS.size()));
        player.displayClientMessage(Component.translatable(key), true);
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
    private static ItemStack swapSource(ServerPlayer player, int button) {
        return button >= 0 && button < player.getInventory().getContainerSize()
                ? player.getInventory().getItem(button)
                : ItemStack.EMPTY;
    }

    private static boolean isApple(ItemStack stack) {
        return !stack.isEmpty() && CosmicAppleItem.isCosmicApple(stack);
    }
}
