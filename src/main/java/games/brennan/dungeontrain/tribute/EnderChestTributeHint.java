package games.brennan.dungeontrain.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.EnderChestTributeHintPacket;
import games.brennan.dungeontrain.player.EnderChestOlderItems;
import games.brennan.dungeontrain.player.LoseAllOnDeath;
import games.brennan.dungeontrain.portal.tribute.TributeRoomKeys;
import games.brennan.enderchestpersistence.EnderChestStore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * Players from before perks had their Ender Chest emptied into their Tribute Chest by the tribute room
 * hopper, and then found it empty. When one of them opens an Ender Chest while their Tribute Chest holds
 * something, the client is told it may show a "?" saying where the old contents went, and what is there
 * ({@code client.EnderChestTributeHintClient}, which shows it only while the chest is empty).
 *
 * <p>Never in Free Play: the rule ({@link LoseAllOnDeath#applies}) must hold, and Free Play's chest is never
 * moved.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class EnderChestTributeHint {

    private static final Logger LOGGER = LogUtils.getLogger();

    private EnderChestTributeHint() {}

    /** The whole decision but for the chest being empty, which the client checks as it changes. */
    public static boolean shouldSend(boolean rule, boolean playedBefore, boolean tributeHasItems) {
        return rule && playedBefore && tributeHasItems;
    }

    @SubscribeEvent
    public static void onOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!(event.getContainer() instanceof ChestMenu chest) || chest.getContainer() != player.getEnderChestInventory()) return;
        try {
            if (!LoseAllOnDeath.applies(player)) return;
            boolean playedBefore = EnderChestOlderItems.playedBefore(EnderChestStore.file(player.getUUID())).orElse(false);
            if (!playedBefore) return;
            String key = TributeRoomKeys.keyFor(player.serverLevel(), player);
            List<ItemStack> tributeItems = stacks(TributeChests.load(player.getUUID(), key, player.registryAccess()));
            if (shouldSend(true, playedBefore, !tributeItems.isEmpty())) {
                PacketDistributor.sendToPlayer(player, new EnderChestTributeHintPacket(chest.containerId, tributeItems));
            }
        } catch (RuntimeException e) {
            // Only a hint: never let it get in the way of opening the chest.
            LOGGER.warn("[DungeonTrain] Ender Chest hint for {} skipped: {}", player.getGameProfile().getName(), e.toString());
        }
    }

    /** The chest's non-empty stacks, in slot order: what the tooltip shows. */
    static List<ItemStack> stacks(TributeChestContents contents) {
        List<ItemStack> out = new ArrayList<>();
        for (int slot = 0; slot < TributeChestStore.SIZE; slot++) {
            ItemStack stack = contents.get(slot);
            if (!stack.isEmpty()) out.add(stack.copy());
        }
        return List.copyOf(out);
    }
}
