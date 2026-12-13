package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.net.relay.OwnerProofCooldown;
import games.brennan.dungeontrain.net.relay.OwnerProofCooldown.Outcome;
import games.brennan.dungeontrain.net.relay.OwnerProofId;
import games.brennan.dungeontrain.net.relay.OwnerProofPass;
import games.brennan.dungeontrain.net.relay.OwnerProofTokenAge;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.slf4j.Logger;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The client half of a relay owner proof: tell Mojang's session server that this signed-in account
 * is "joining" the relay's {@code serverId}, exactly as the vanilla client does when it joins an
 * online-mode server. The relay then asks {@code hasJoined} and learns which account did it — the
 * access token itself never leaves this client for anywhere but Mojang.
 *
 * <p>Every caller proves through {@link #prove}, which goes through the shared
 * {@link OwnerProofCooldown}: after a failed join nobody asks the relay or Mojang again until the
 * brake lifts.</p>
 *
 * <p>Client-only. {@code RelayOwnerProof} reaches this only after checking it is running on the
 * physical client, so a dedicated server never loads the class.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class OwnerProofJoin {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The token's age is logged once on the first good join of a session, as a baseline. */
    private static final AtomicBoolean BASELINE_LOGGED = new AtomicBoolean();

    private OwnerProofJoin() {}

    /**
     * Proof for {@code uuid} on the relay at {@code baseUrl}: this session's proof pass when one is held
     * ({@link OwnerProofPass}: no Mojang call), else a relay challenge joined as {@code uuid} and swapped for
     * a pass. Completes with the value the relay will now accept as {@code serverId}, or "" when there is none (held back by the cooldown, an
     * offline account, the relay or Mojang saying no). Never completes exceptionally.
     */
    public static CompletableFuture<String> prove(UUID uuid, String baseUrl) {
        if (uuid == null) return CompletableFuture.completedFuture("");
        String name = signedInName(uuid);
        if (name == null) return CompletableFuture.completedFuture("");
        return OwnerProofPass.shared().obtain(uuid, name, baseUrl, () -> OwnerProofCooldown.shared().prove(
            () -> SharedCarriageClient.ownerProofChallenge(uuid.toString(), baseUrl),
            serverId -> attempt(uuid, serverId)));
    }

    /** The signed-in account's name when it is {@code uuid}'s, else null (nothing this client can prove). */
    private static String signedInName(UUID uuid) {
        try {
            Minecraft mc = Minecraft.getInstance();
            User user = mc == null ? null : mc.getUser();
            if (user == null || !uuid.equals(user.getProfileId())) return null;
            return user.getName();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Join {@code serverId} as the signed-in account, if that account is {@code expected}. Blocking —
     * it is a Mojang round trip. {@link Outcome#SKIPPED} for a local reason (an offline/dev account, a
     * different account from the player asking, a {@code serverId} not of the relay's challenge shape
     * ({@link OwnerProofId}): anything else could be another server's login, and is never joined).
     */
    static Outcome attempt(UUID expected, String serverId) {
        User user;
        try {
            Minecraft mc = Minecraft.getInstance();
            user = mc == null ? null : mc.getUser();
            if (user == null || serverId == null || serverId.isEmpty()) return Outcome.SKIPPED;
            if (!OwnerProofId.acceptable(serverId)) {
                LOGGER.info("[DungeonTrain] Relay owner proof: challenge refused (unexpected shape)");
                return Outcome.SKIPPED;
            }
            if (user.getType() != User.Type.MSA) return Outcome.SKIPPED;   // offline/legacy: nothing Mojang can vouch for
            if (!user.getProfileId().equals(expected)) return Outcome.SKIPPED;
            mc.getMinecraftSessionService().joinServer(user.getProfileId(), user.getAccessToken(), serverId);
        } catch (Throwable t) {
            Outcome outcome = OwnerProofCooldown.classify(t);
            if (outcome == Outcome.REFUSED) {
                LOGGER.info("[DungeonTrain] Relay owner proof: Mojang refused the session join — {} ({})",
                    t.toString(), tokenAge());
            } else {
                LOGGER.info("[DungeonTrain] Relay owner proof: session join failed — {}", t.toString());
            }
            return outcome;
        }
        if (BASELINE_LOGGED.compareAndSet(false, true)) {
            LOGGER.info("[DungeonTrain] Relay owner proof: first session join OK ({})", tokenAge());
        }
        return Outcome.JOINED;
    }

    /** The token's issue/expiry times, never the token. */
    private static String tokenAge() {
        try {
            User user = Minecraft.getInstance().getUser();
            return OwnerProofTokenAge.describe(user == null ? null : user.getAccessToken(), System.currentTimeMillis());
        } catch (Throwable t) {
            return "token age unknown";
        }
    }
}
