package games.brennan.dungeontrain.provenance;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.chest.ChestWrites;
import games.brennan.dungeontrain.compat.BackpackContents;
import games.brennan.dungeontrain.hack.HackContainerCheck;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.UUID;

/**
 * Keeps held items in line with the relay's hacked-item registry ({@link HackedItem#recognise}): once a
 * second over every fair-play player's inventory, Edible Backpacks slots, cursor and ender chest, and
 * over a container's slots when it is opened; inside shulker boxes, bundles and backpacks too. Fetches the registry at server
 * start and every ten minutes. No-throw.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class HackedFlagSweep {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SWEEP_INTERVAL_TICKS = 20;
    private static final int REFRESH_INTERVAL_TICKS = 20 * 60 * 10;

    private HackedFlagSweep() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        HackedRegistry.refreshAsync();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        int tick = server.getTickCount();
        if (tick % REFRESH_INTERVAL_TICKS == 0 && tick > 0) HackedRegistry.refreshAsync();
        if (tick % SWEEP_INTERVAL_TICKS != 0) return;
        try {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (!fairPlay(player)) continue;
                recogniseAll(player.getInventory(), player.getUUID());
                BackpackContents.edit(player, stack -> recogniseDeep(stack, player.getUUID()));
                ChestWrites.write(player, "flag sweep", () -> recogniseAll(player.getEnderChestInventory(), player.getUUID()));
                recogniseDeep(player.containerMenu.getCarried(), player.getUUID());
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] hacked flag sweep failed: {}", t.toString());
        }
    }

    /** A chest, shulker or other container: its items are seen as soon as it opens. */
    @SubscribeEvent
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        try {
            if (!(event.getEntity() instanceof ServerPlayer player) || !fairPlay(player)) return;
            ChestWrites.write(player, "flag sweep", () -> recogniseMenu(event.getContainer(), player));
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] hacked flag container check failed: {}", t.toString());
        }
    }

    private static void recogniseMenu(AbstractContainerMenu menu, ServerPlayer player) {
        for (Slot slot : menu.slots) {
            if (slot.container == player.getInventory()) continue;
            // The stack was edited in place: mark the container dirty so it saves and syncs.
            if (recogniseDeep(slot.getItem(), player.getUUID())) slot.setChanged();
        }
    }

    /** Every stack in {@code container}, deep; marks it changed when a flag came or went. */
    private static void recogniseAll(Container container, UUID player) {
        boolean changed = false;
        for (int i = 0; i < container.getContainerSize(); i++) changed |= recogniseDeep(container.getItem(i), player);
        if (changed) container.setChanged();
    }

    /**
     * {@link HackedItem#recognise} {@code stack} and every item inside it (shulker boxes, bundles, backpacks,
     * nested ones included; changed copies are written back). True when a flag came or went. Public for the dev self-test.
     */
    public static boolean recogniseDeep(ItemStack stack, UUID player) {
        return HackContainerCheck.checkDeep(stack, s -> HackedItem.flag(s).isPresent(), s -> HackedItem.recognise(s, player));
    }

    private static boolean fairPlay(ServerPlayer player) {
        return !(player instanceof FakePlayer) && !RunIntegrity.isCheated(player);
    }
}
