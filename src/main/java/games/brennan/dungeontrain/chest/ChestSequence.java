package games.brennan.dungeontrain.chest;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.ReopenedEnderChest;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * When a player's Ender Chest is checked. One handler does both checks of a moment, in order: first
 * {@link ChestGuard} (did anything change it that shouldn't), then {@link ReopenedEnderChest} (may it hold
 * what the player put in). Both must be done before EnderChestPersistence writes it (NORMAL, LOW for a game
 * mode), so they run at HIGHEST.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ChestSequence {

    private static final int SECOND = 20;

    private ChestSequence() {}

    /** Before EnderChestPersistence reads the file: it may still carry an older chest into it, or mend it. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ChestGuard.forget(player.getUUID());
        ChestReports.forget(player.getUUID());
        ChestFileRecord.check(player.getUUID()).forEach((slot, found) -> ChestReports.fileChanged(player, slot, found));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onSave(PlayerEvent.SaveToFile event) {
        if (event.getEntity() instanceof ServerPlayer player) beforeWrite(player, "save");
    }

    /** The file is written. After a logout this is the last save there is. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterSave(PlayerEvent.SaveToFile event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ChestFileRecord.written(player.getUUID());
        ChestGuard.saved(player);
    }

    /** Logout writes the chest, and then the game saves the player, which writes it again. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        beforeWrite(player, "logout");
        ReopenedEnderChest.forget(player);
        ChestReports.send(player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ChestFileRecord.written(player.getUUID());
        ChestGuard.leaving(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onGameMode(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) beforeWrite(player, "game mode");
    }

    /** After EnderChestPersistence (LOW) swapped in the new game mode's chest. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterGameMode(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || ChestGuard.slotOf(player) == null) return;
        ChestGuard.rebase(player, event.getNewGameMode());
        ChestFileRecord.written(player.getUUID());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMenuOpened(PlayerContainerEvent.Open event) {
        if (event.getEntity() instanceof ServerPlayer player) ChestGuard.verify(player, "opened");
    }

    /** LOWEST, after the sweeps that stamp items in a player's hands. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerTick(ServerTickEvent.Post event) {
        boolean second = event.getServer().getTickCount() % SECOND == 0;
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            ChestGuard.tick(player, second);
            if (second) ChestReports.send(player);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ChestGuard.clear();
        ChestReports.clear();
        ChestFileRecord.forgetAll();
    }

    private static void beforeWrite(ServerPlayer player, String why) {
        ChestWrites.write(player, why, () -> ReopenedEnderChest.commit(player));
        ChestWrites.aboutToSave(player);
    }
}
