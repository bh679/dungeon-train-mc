package games.brennan.dungeontrain.net.relay;

import games.brennan.dungeontrain.DungeonTrain;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * The server vouchers players on this server handed it: one per player, the newest. A voucher is what a
 * player's own game gets from the relay (for its Mojang-backed proof) so the server they joined can show
 * the relay that a run or a report really is about them. It is good for an hour, on a handful of routes
 * (run summaries, hack reports, chest changes), and for nothing else of theirs.
 *
 * <p><b>Memory only.</b> A voucher is never written to disk, never logged and never put in a queued
 * request: {@link RelayOutbox} adds it to a copy as the request is sent. It is kept for its hour after
 * the player leaves, so a report still waiting to be sent goes out backed.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PlayerVouchers {

    static final String PREFIX = "dtv1.";
    /** How long a voucher is offered; the relay issues them for an hour and checks the time itself. */
    static final long KEEP_MS = 60L * 60L * 1000L;
    private static final Pattern SHAPE = Pattern.compile("dtv1\\.[A-Za-z0-9_-]{8,400}\\.[A-Za-z0-9_-]{16,100}");
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final int MAX_HELD = 2000;

    private record Held(String name, String baseUrl, String voucher, long atMs) {}

    private static final Map<UUID, Held> HELD = new ConcurrentHashMap<>();

    private PlayerVouchers() {}

    /** Whether {@code voucher} looks like one. The relay is what decides whether it is good. */
    public static boolean acceptable(String voucher) {
        return voucher != null && SHAPE.matcher(voucher).matches();
    }

    /** Keep {@code uuid}'s newest voucher. Ignores anything that is not voucher-shaped. */
    public static void put(UUID uuid, String name, String baseUrl, String voucher, long nowMs) {
        if (uuid == null || baseUrl == null || name == null || !NAME.matcher(name).matches() || !acceptable(voucher)) {
            return;
        }
        if (HELD.size() >= MAX_HELD && !HELD.containsKey(uuid)) prune(nowMs);
        if (HELD.size() >= MAX_HELD && !HELD.containsKey(uuid)) return;
        HELD.put(uuid, new Held(name, baseUrl, voucher, nowMs));
    }

    /** The proof to send for {@code uuid} to the relay at {@code baseUrl}, or null when none is held. */
    public static SharedCarriageClient.OwnerProof proof(UUID uuid, String baseUrl, long nowMs) {
        if (uuid == null || baseUrl == null) return null;
        Held held = HELD.get(uuid);
        if (held == null) return null;
        if (nowMs - held.atMs() > KEEP_MS) {
            HELD.remove(uuid, held);
            return null;
        }
        // A voucher is for one relay: never offered to another address.
        if (!held.baseUrl().equals(baseUrl)) return null;
        return new SharedCarriageClient.OwnerProof(held.name(), held.voucher());
    }

    static boolean isVoucher(String serverId) {
        return serverId != null && serverId.startsWith(PREFIX);
    }

    private static void prune(long nowMs) {
        HELD.entrySet().removeIf(e -> nowMs - e.getValue().atMs() > KEEP_MS);
    }

    static void clearForTests() {
        HELD.clear();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        HELD.clear();
    }
}
