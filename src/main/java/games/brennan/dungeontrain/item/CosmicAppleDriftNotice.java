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
 *
 * <p>Storage in the player's own tribute room (on their death visit, or standing on the train) gets the first line
 * too: the room is saved without its apples
 * ({@code portal.tribute.TributeRoomBlob}), so one put there is gone next run.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class CosmicAppleDriftNotice {

    /** The lines, picked at random. */
    public static final List<String> MESSAGE_KEYS = List.of(
            "message.dungeontrain.cosmic_apple.drifting.1",
            "message.dungeontrain.cosmic_apple.drifting.2");

    /** The line for storage in the player's own tribute room: the carriage one would not fit. */
    static final List<String> TRIBUTE_ROOM_KEYS = MESSAGE_KEYS.subList(0, 1);

    /** A right-click on a drifting carriage's (or own tribute room's) block, waiting for the menu it opens this tick. */
    private record Pending(long gameTime, List<String> lines) {}

    /** An open menu on storage an apple won't come back from, and what the apple says there. */
    private record Open(int containerId, List<String> lines) {}

    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();
    /** The container id of each player's open menu on drifting storage. */
    private static final Map<UUID, Open> DRIFTING_MENU = new ConcurrentHashMap<>();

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
        if (inst != null && !inst.isCulled()) {
            PENDING.put(player.getUUID(), new Pending(level.getGameTime(), MESSAGE_KEYS));
        } else if (inOwnTributeRoom(level, player, event.getPos())) {
            // Tribute rooms keep no Cosmic Apples (portal.tribute.TributeRoomBlob): it goes in, but not into next run.
            PENDING.put(player.getUUID(), new Pending(level.getGameTime(), TRIBUTE_ROOM_KEYS));
        } else {
            PENDING.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Pending pending = PENDING.remove(player.getUUID());
        // The Tribute Chest refuses an apple with its own line (CosmicAppleEnderChestRefusal#refusesApple).
        if (pending != null && pending.gameTime() == player.serverLevel().getGameTime()
                && !(event.getContainer() instanceof games.brennan.dungeontrain.tribute.TributeChestMenu)) {
            DRIFTING_MENU.put(player.getUUID(), new Open(event.getContainer().containerId, pending.lines()));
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
        Open drifting = DRIFTING_MENU.get(sp.getUUID());
        if (drifting == null || drifting.containerId() != menu.containerId) return;
        if (CosmicAppleEnderChestRefusal.wouldPutAppleIn(menu, slotId, button, type, player,
                slot -> !(slot.container instanceof Inventory))) {
            List<String> lines = drifting.lines();
            String key = lines.get(sp.getRandom().nextInt(lines.size()));
            sp.displayClientMessage(Component.translatable(key), true);
        }
    }

    /**
     * A block of {@code player}'s own tribute room: on their death visit to it (where its chests open and what is put
     * in them is saved), or standing on the train as their own (not a stranger's, which is never saved).
     */
    private static boolean inOwnTributeRoom(ServerLevel level, ServerPlayer player, net.minecraft.core.BlockPos pos) {
        games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions.Session visit =
            games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions.get(player.getUUID());
        if (visit != null && visit.window().isInside(pos)) return true;
        games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry.Standing room =
            games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry.at(level.dimension(), pos);
        return room != null && !room.found();
    }
}
