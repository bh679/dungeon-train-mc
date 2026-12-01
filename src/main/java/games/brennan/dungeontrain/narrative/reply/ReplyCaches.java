package games.brennan.dungeontrain.narrative.reply;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.discord.WorldInfoReporter;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.event.SharedBookReadMirror;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player reply state, kept fresh from the relay on a slow server tick:
 * <ul>
 *   <li><b>Unlocked</b> — replies this player may now find in loot (they read the book before each).
 *       Refetched a few seconds after their read set grows ({@link #markUnlockDirty}).</li>
 *   <li><b>Mail</b> — replies to books this player wrote, for the mailbox ({@link ReplyMail}).
 *       Refetched every minute, and only for a player who gave network consent.</li>
 * </ul>
 * Everything here is read from memory; nothing on the game thread waits on the network.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ReplyCaches {

    static final long UNLOCK_DEBOUNCE_MS = 5_000L;
    static final long MAIL_INTERVAL_MS = 60_000L;
    static final long PROBE_INTERVAL_MS = 600_000L;
    private static final int TICK_PERIOD = 20;

    private static final Map<UUID, List<ReplyBooks.ReplyBook>> UNLOCKED = new ConcurrentHashMap<>();
    private static final Map<UUID, List<ReplyBooks.ReplyBook>> MAIL = new ConcurrentHashMap<>();
    /** Player → when their unlock list went stale (0 = fresh). */
    private static final Map<UUID, Long> UNLOCK_DIRTY_SINCE = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_MAIL = new ConcurrentHashMap<>();
    private static final Set<UUID> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static volatile long lastProbe = 0L;
    private static int tick = 0;

    private ReplyCaches() {}

    /** The player's read set changed: refresh what they have unlocked, soon. */
    public static void markUnlockDirty(UUID player) {
        if (player != null) UNLOCK_DIRTY_SINCE.putIfAbsent(player, System.currentTimeMillis());
    }

    static List<ReplyBooks.ReplyBook> unlocked(UUID player) {
        return UNLOCKED.getOrDefault(player, List.of());
    }

    static List<ReplyBooks.ReplyBook> mail(UUID player) {
        return MAIL.getOrDefault(player, List.of());
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (++tick % TICK_PERIOD != 0) return;
        MinecraftServer server = event.getServer();
        long now = System.currentTimeMillis();
        if (!ReplyRelay.supported()) {
            if (now - lastProbe >= PROBE_INTERVAL_MS) {
                lastProbe = now;
                ReplyRelay.probe();
            }
            if (!ReplyRelay.supported()) return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            refreshUnlocked(server, player, now);
            refreshMail(server, player, now);
        }
    }

    private static void refreshUnlocked(MinecraftServer server, ServerPlayer player, long now) {
        UUID id = player.getUUID();
        Long since = UNLOCK_DIRTY_SINCE.get(id);
        if (since == null || now - since < UNLOCK_DEBOUNCE_MS) return;
        if (!IN_FLIGHT.add(id)) return;
        UNLOCK_DIRTY_SINCE.remove(id);
        Set<Integer> read = SharedBookReadMirror.snapshot(player);
        if (read.isEmpty()) {
            IN_FLIGHT.remove(id);
            return;
        }
        ReplyRelay.fetchUnlocked(read, WorldInfoReporter.clientLanguage(player), ContentModeMirror.isKid(player))
                .whenComplete((list, err) -> {
                    IN_FLIGHT.remove(id);
                    if (list != null) UNLOCKED.put(id, List.copyOf(list));
                });
    }

    private static void refreshMail(MinecraftServer server, ServerPlayer player, long now) {
        UUID id = player.getUUID();
        if (!NetworkConsentMirror.isGranted(player)) {
            MAIL.remove(id);
            return;
        }
        Long last = LAST_MAIL.get(id);
        if (last != null && now - last < MAIL_INTERVAL_MS) return;
        LAST_MAIL.put(id, now);
        ReplyRelay.fetchMail(id.toString().replace("-", ""), ReplyMail.alreadyHas(player))
                .whenComplete((list, err) -> {
                    if (list == null) return;
                    List<ReplyBooks.ReplyBook> fresh = List.copyOf(list);
                    List<ReplyBooks.ReplyBook> old = MAIL.put(id, fresh);
                    if (!sameIds(old, fresh)) server.execute(() -> ReplyMail.fireChanged(id));
                });
    }

    private static boolean sameIds(List<ReplyBooks.ReplyBook> a, List<ReplyBooks.ReplyBook> b) {
        if (a == null) return b.isEmpty();
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).id() != b.get(i).id()) return false;
        }
        return true;
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        markUnlockDirty(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        UNLOCKED.remove(id);
        MAIL.remove(id);
        UNLOCK_DIRTY_SINCE.remove(id);
        LAST_MAIL.remove(id);
        ReplyMail.forget(id);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        UNLOCKED.clear();
        MAIL.clear();
        UNLOCK_DIRTY_SINCE.clear();
        LAST_MAIL.clear();
        IN_FLIGHT.clear();
        ReplyBooks.clear();
        ReplyMail.clearAll();
    }
}
