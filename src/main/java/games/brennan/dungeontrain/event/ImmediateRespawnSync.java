package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.player.ImmediateRespawnMode;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Tells clients when Immediate Respawn means {@link ImmediateRespawnMode#NEW_WORLD}, on login and whenever
 * the setting changes. Vanilla tells them only whether its own rule is on. Changes are found by reading the
 * two rules once a second, so it does not matter which of them changed, or how.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ImmediateRespawnSync {

    private static final int CHECK_INTERVAL_TICKS = 20;

    /** What everyone was last told this server run; null before the first check. */
    private static ImmediateRespawnMode lastTold;

    private ImmediateRespawnSync() {}

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.server == null) return;
        player.connection.send(packet(ImmediateRespawnMode.of(player.server.getGameRules())));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % CHECK_INTERVAL_TICKS != 0) return;
        ImmediateRespawnMode now = ImmediateRespawnMode.of(event.getServer().getGameRules());
        if (now == lastTold) return;
        lastTold = now;
        event.getServer().getPlayerList().broadcastAll(packet(now));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        lastTold = null;
    }

    private static ClientboundGameEventPacket packet(ImmediateRespawnMode mode) {
        return new ClientboundGameEventPacket(ClientboundGameEventPacket.IMMEDIATE_RESPAWN, mode.eventValue());
    }
}
