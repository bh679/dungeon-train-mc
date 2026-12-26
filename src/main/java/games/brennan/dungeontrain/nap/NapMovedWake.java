package games.brennan.dungeontrain.nap;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.UUID;

/**
 * A run woken from a saved run that had already moved to another computer is Free Play.
 *
 * <p>The saved run lives on the Dungeon Train server, which hands it to one computer at a time
 * ({@code net.relay.NapFollowClient}). A computer that was offline can still wake its old copy; the server
 * says so when the wake is reported ({@link NapWakeReports#answered}, noted in {@link NapWakeOrigins}).
 * This marks that world's run the next time its player is in it: at login, or within
 * {@value #CHECK_TICKS} ticks of the answer arriving mid-run.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class NapMovedWake {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String CAUSE_KEY = "chat.dungeontrain.free_play.cause.nap_moved";
    static final int CHECK_TICKS = 100;

    private NapMovedWake() {}

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) check(player);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % CHECK_TICKS != 0 || !NapWakeOrigins.takeNews()) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) check(player);
    }

    private static void check(ServerPlayer player) {
        try {
            String level = NapService.levelIdOf(player.getServer());
            if (level == null) return;
            NapWakeOrigins origins = NapWakeOrigins.local();
            for (UUID napId : origins.movedIn(player.getUUID(), level)) {
                LOGGER.info("[DungeonTrain] Nap {} had moved to another computer before it woke here; this run is Free Play.", napId);
                RunIntegrity.markCheated(player, Component.translatable(CAUSE_KEY));
                origins.settle(napId);
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Moved-nap check failed for {}", player.getGameProfile().getName(), e);
        }
    }
}
