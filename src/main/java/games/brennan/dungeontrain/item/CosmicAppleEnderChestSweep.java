package games.brennan.dungeontrain.item;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.chest.ChestWrites;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import org.slf4j.Logger;

import java.util.function.UnaryOperator;

/**
 * An Ender Chest never holds a Cosmic Apple: one found in it is deleted, and one inside a box or bundle there is
 * taken out of it ({@link CosmicAppleStrip}). Putting one in is refused already ({@link CosmicAppleEnderChestRefusal});
 * this is for one that is there anyway, from before that or from anywhere else.
 *
 * <p>Looked at whenever the game looks at the chest: when it is loaded at login and swapped for another slot
 * ({@code compat.EnderChestLockBridge}), when its screen opens, and before a death visit's hopper takes from it
 * ({@code tribute.TributeHopperCapabilities}), so no hopper ever carries an apple out. The change is ours
 * ({@link ChestWrites}) and is written to disk at once. Nothing is said to the player. Server thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class CosmicAppleEnderChestSweep {

    private static final Logger LOGGER = LogUtils.getLogger();

    private CosmicAppleEnderChestSweep() {}

    /** Delete every Cosmic Apple in {@code player}'s live Ender Chest. Does nothing (no write) when there is none. */
    public static void clean(ServerPlayer player) {
        PlayerEnderChestContainer chest = player.getEnderChestInventory();
        if (count(chest) == 0) return;
        int changed = ChestWrites.write(player, "cosmic-apples", () -> strip(chest, CosmicAppleStrip::withoutApples));
        if (changed == 0) return;
        ChestWrites.checkpoint(player);
        LOGGER.info("[DungeonTrain] Ender Chest: deleted the Cosmic Apples in {} slot(s) of {}'s chest",
            changed, player.getGameProfile().getName());
    }

    /** How many slots of {@code chest} hold an apple, or something holding one. */
    private static int count(Container chest) {
        int n = 0;
        for (int i = 0; i < chest.getContainerSize(); i++) {
            ItemStack stack = chest.getItem(i);
            if (!stack.isEmpty() && CosmicAppleStrip.withoutApples(stack) != stack) n++;
        }
        return n;
    }

    /**
     * Put {@code without} of each slot of {@code chest} in its place, where it differs (by identity); how many slots
     * changed. Pure but for {@code chest}, for tests.
     */
    static int strip(Container chest, UnaryOperator<ItemStack> without) {
        int changed = 0;
        for (int i = 0; i < chest.getContainerSize(); i++) {
            ItemStack stack = chest.getItem(i);
            if (stack.isEmpty()) continue;
            ItemStack kept = without.apply(stack);
            if (kept == stack) continue;
            chest.setItem(i, kept);
            changed++;
        }
        if (changed > 0) chest.setChanged();
        return changed;
    }

    /** The chest's screen opened: any apple in it goes before the player sees it. */
    @SubscribeEvent
    public static void onOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        for (Slot slot : event.getContainer().slots) {
            if (slot.container instanceof PlayerEnderChestContainer) {
                clean(player);
                return;
            }
        }
    }
}
