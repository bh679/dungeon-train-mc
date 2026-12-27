package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.slf4j.Logger;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * The client half of a player backup's owner proof ({@code backup/BackupProof}): when the backup is
 * this client's own signed-in Microsoft account, ask the relay for a serverId and join it through
 * Mojang ({@link OwnerProofJoin#prove}). Client-only; {@code BackupProof} reaches it only on the physical
 * client.
 */
@OnlyIn(Dist.CLIENT)
public final class BackupProofClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    private BackupProofClient() {}

    /**
     * The signed-in account's name when this client may prove {@code uuid}: its own Microsoft account, with
     * network consent given. Else null. Local checks only; never throws.
     */
    public static String provableName(UUID uuid) {
        try {
            Minecraft mc = Minecraft.getInstance();
            User user = mc == null ? null : mc.getUser();
            if (user == null || user.getType() != User.Type.MSA || !user.getProfileId().equals(uuid)) return null;
            return DiscordPresenceClientConfig.isGranted() ? user.getName() : null;
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] Account check for a relay proof failed: {}", t.toString());
            return null;
        }
    }

    /** A proof for {@code uuid32} at {@code baseUrl}, or null. Blocking; never throws. */
    public static SharedCarriageClient.OwnerProof prove(String uuid32, String baseUrl) {
        try {
            Minecraft mc = Minecraft.getInstance();
            User user = mc == null ? null : mc.getUser();
            if (user == null || user.getType() != User.Type.MSA) return null;
            UUID uuid = user.getProfileId();
            if (!uuid.toString().replace("-", "").equals(uuid32)) return null;   // someone else's backup
            // Held back by the shared cooldown → "" at once, so a backup never waits out the timeout.
            String serverId = OwnerProofJoin.prove(uuid, baseUrl).get(20, TimeUnit.SECONDS);
            if (serverId == null || serverId.isEmpty()) return null;
            return new SharedCarriageClient.OwnerProof(user.getName(), serverId);
        } catch (Exception e) {
            LOGGER.info("[DungeonTrain] Player backup proof: none — {}", e.toString());
            return null;
        }
    }
}
