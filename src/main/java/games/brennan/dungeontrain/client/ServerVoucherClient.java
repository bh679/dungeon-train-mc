package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.ServerVoucherPacket;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

import java.util.UUID;

/**
 * On a server that is not this player's own world, hands the server a voucher so the runs and reports it
 * sends about this player are backed ({@code net/relay/PlayerVouchers}). The player's own game gets the
 * voucher from the relay for its Mojang-backed proof; the server only ever holds the voucher, which is
 * good for an hour and for those few routes.
 *
 * <p>Only with a Microsoft account and the internet allowed here ({@link BackupProofClient#provableName}).
 * An offline account, or an offline-mode server (which knows the player by a different id), ends up with
 * nothing backed: the reports still go, marked as not proven. The voucher is never logged.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ServerVoucherClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final int CHECK_TICKS = 40;
    /** A fresh voucher this often; each is good for an hour. */
    static final long REFRESH_MS = 20L * 60L * 1000L;
    /** After a try that got none (relay down, no account): look again this often. */
    static final long RETRY_MS = 2L * 60L * 1000L;

    private static int ticks;
    /** When the next voucher is due; 0 = as soon as connected. */
    private static volatile long nextAtMs;
    private static volatile boolean inFlight;
    /** Bumped on every login and logout, so an answer for an earlier connection is dropped. */
    private static volatile int session;

    private ServerVoucherClient() {}

    /** Whether a voucher is due. Pure. */
    static boolean due(boolean onOtherServer, boolean inFlight, long nextAtMs, long nowMs) {
        return onOtherServer && !inFlight && nowMs >= nextAtMs;
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        session++;
        nextAtMs = 0L;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        session++;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (++ticks % CHECK_TICKS != 0) return;
        Minecraft mc = Minecraft.getInstance();
        boolean onOtherServer = mc.getConnection() != null && mc.player != null && mc.getSingleplayerServer() == null;
        long now = System.currentTimeMillis();
        if (!due(onOtherServer, inFlight, nextAtMs, now)) return;
        request(mc, now);
    }

    private static void request(Minecraft mc, long now) {
        nextAtMs = now + RETRY_MS;
        User user = mc.getUser();
        UUID uuid = user == null ? null : user.getProfileId();
        String name = uuid == null ? null : BackupProofClient.provableName(uuid);
        if (name == null) return;
        String base = DungeonTrain.relayBaseUrl();
        if (base == null || base.isBlank()) return;
        int forSession = session;
        inFlight = true;
        OwnerProofJoin.prove(uuid, base)
                .thenCompose(pass -> SharedCarriageClient.serverVoucher(uuid.toString(), name, pass, base))
                .whenComplete((voucher, t) -> mc.execute(() -> {
                    inFlight = false;
                    if (t != null || voucher == null || voucher.isEmpty()) return;
                    if (forSession != session || mc.getConnection() == null) return;
                    try {
                        DungeonTrainNet.sendToServer(new ServerVoucherPacket(base, voucher));
                        nextAtMs = System.currentTimeMillis() + REFRESH_MS;
                    } catch (RuntimeException e) {
                        LOGGER.debug("[DungeonTrain] could not hand the server its voucher: {}", e.toString());
                    }
                }));
    }
}
