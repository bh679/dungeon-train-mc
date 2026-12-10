package games.brennan.dungeontrain.item;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.train.SharedCarriageLookup;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The apple's line when a player puts a Cosmic Apple (or a box or bundle holding one) into storage aboard
 * a drifting carriage. It goes in; the line only says it won't travel on with the carriage, since drifting
 * builds lose their apples on the way to the next world ({@link CosmicAppleNbtStrip}). Sent like the Ender
 * Chest line ({@link CosmicAppleEnderChestRefusal}): an action-bar message that
 * {@code client.CosmicAppleRefusalNotice} draws above the open chest screen.
 *
 * <p>A menu counts as drifting storage when it opens in the same tick the player right-clicked a block of a
 * drifting carriage ({@link SharedCarriageLookup#byBlockPos}), the way the carriage advancements tell a
 * carriage chest apart. Only clicks into the menu's own slots count, never the player's inventory.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class CosmicAppleDriftNotice {

    /** The lines, picked at random. */
    public static final List<String> MESSAGE_KEYS = List.of(
            "message.dungeontrain.cosmic_apple.drifting.1",
            "message.dungeontrain.cosmic_apple.drifting.2");

    /** A right-click on a drifting carriage's block, waiting for the menu it opens this tick. */
    private record Pending(long gameTime) {}

    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();
    /** The container id of each player's open menu on drifting storage. */
    private static final Map<UUID, Integer> DRIFTING_MENU = new ConcurrentHashMap<>();

    private CosmicAppleDriftNotice() {}

    /** True when {@code key} is one of the apple's lines. */
    public static boolean isMessageKey(String key) {
        return MESSAGE_KEYS.contains(key);
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        SharedCarriageRegistry.Instance inst = SharedCarriageLookup.byBlockPos(level, event.getPos());
        if (inst == null || inst.isCulled()) {
            PENDING.remove(player.getUUID());
            return;
        }
        PENDING.put(player.getUUID(), new Pending(level.getGameTime()));
    }

    @SubscribeEvent
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Pending pending = PENDING.remove(player.getUUID());
        if (pending != null && pending.gameTime() == player.serverLevel().getGameTime()) {
            DRIFTING_MENU.put(player.getUUID(), event.getContainer().containerId);
        } else {
            DRIFTING_MENU.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onContainerClose(PlayerContainerEvent.Close event) {
        DRIFTING_MENU.remove(event.getEntity().getUUID());
    }

    /** Called at the head of every menu click; on the server, says a line if it puts an apple in drifting storage. */
    public static void onClick(AbstractContainerMenu menu, int slotId, int button, ClickType type, Player player) {
        if (!(player instanceof ServerPlayer sp)) return;
        Integer drifting = DRIFTING_MENU.get(sp.getUUID());
        if (drifting == null || drifting != menu.containerId) return;
        if (CosmicAppleEnderChestRefusal.wouldPutAppleIn(menu, slotId, button, type, player,
                slot -> !(slot.container instanceof Inventory))) {
            String key = MESSAGE_KEYS.get(sp.getRandom().nextInt(MESSAGE_KEYS.size()));
            sp.displayClientMessage(Component.translatable(key), true);
        }
    }
}
