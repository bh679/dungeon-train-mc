package games.brennan.dungeontrain.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.backup.BackupProof;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.relay.TributeRoomClient;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * "Share My Tribute Room": whether other players may meet this player's tribute rooms on their trains. On by default.
 *
 * <p>The relay is told at once, with a proof of the account, and again on the next join if it couldn't be. Until it has
 * been told, a change is remembered per account ({@link TributeRoomShareTold}): several accounts can play from one game
 * folder, and each has its own rooms on the relay.</p>
 */
public final class TributeRoomShareClient {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final AtomicBoolean SENDING = new AtomicBoolean();

    private TributeRoomShareClient() {}

    public static boolean isOn() {
        return ClientDisplayConfig.isTributeRoomShared();
    }

    /** Tell the relay, if it doesn't know this answer yet. Any thread; returns at once. */
    public static void sync() {
        // With internet features off nothing is sent; the answer waits for a join with them on.
        if (!games.brennan.discordpresence.config.DiscordPresenceClientConfig.isGranted()) return;
        boolean share = isOn();
        String uuid = Minecraft.getInstance().getUser().getProfileId().toString().replace("-", "");
        java.util.List<String> told = TributeRoomShareTold.seeded(ClientDisplayConfig.tributeRoomShareToldBy(), uuid,
            ClientDisplayConfig.isTributeRoomShareTold());
        ClientDisplayConfig.setTributeRoomShareToldBy(told);
        if (!TributeRoomShareTold.needsTelling(told, uuid, share)) return;
        if (!SENDING.compareAndSet(false, true)) return;
        String base = DungeonTrain.relayBaseUrl();
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        body.addProperty("share", share);
        // The proof is a Mojang round trip.
        CompletableFuture.supplyAsync(() -> JsonParser.parseString(BackupProof.withProof(body.toString(), base)).getAsJsonObject())
            .thenCompose(TributeRoomClient::share)
            .whenComplete((ok, error) -> Minecraft.getInstance().execute(() -> {
                SENDING.set(false);
                if (error != null || !Boolean.TRUE.equals(ok)) {
                    LOGGER.info("[DungeonTrain] Share My Tribute Room ({}) not told to the relay yet; tried again at the next join", share);
                    return;
                }
                ClientDisplayConfig.setTributeRoomShareToldBy(
                    TributeRoomShareTold.with(ClientDisplayConfig.tributeRoomShareToldBy(), uuid, share));
                if (share != isOn()) sync(); // flipped again meanwhile
            }));
    }
}
