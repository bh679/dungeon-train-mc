package games.brennan.dungeontrain.narrative.reply;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.discord.WorldInfoReporter;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.event.PoliticalFilterMirror;
import games.brennan.dungeontrain.event.SharedBookReadMirror;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player reply state, kept fresh from the relay on a slow server tick:
 * <ul>
 *   <li><b>Unlocked</b> — replies this player may now find in loot (they read the book before each).
 *       Refetched a few seconds after their read set grows ({@link #markUnlockDirty}), and again after a
 *       failed fetch.</li>
 *   <li><b>Mail</b> — replies to books this player wrote, for the mailbox ({@link ReplyMail}). Only for a
 *       player who gave network consent, and only once their held ids are in ({@link MailLoginGate}).
 *       A poll every minute first asks the relay's cheap peek whether their mail changed, and then asks
 *       only for letters the server does not hold yet ({@link MailExclude}), so letters waiting unheld are
 *       not downloaded again; a full refresh at login and every {@link #MAIL_FULL_MS} lets a reply that was
 *       withdrawn leave the cache. A relay without peek or paging is polled as before.</li>
 * </ul>
 * Everything here is read from memory; nothing on the game thread waits on the network. A fetch result
 * for a player who has logged out (or logged in again since) is dropped.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ReplyCaches {

    static final long UNLOCK_DEBOUNCE_MS = 5_000L;
    static final long MAIL_INTERVAL_MS = 60_000L;
    static final long MAIL_FULL_MS = 15L * 60_000L;
    private static final int TICK_PERIOD = 20;

    private static final Map<UUID, List<ReplyBooks.ReplyBook>> UNLOCKED = new ConcurrentHashMap<>();
    private static final Map<UUID, List<ReplyBooks.ReplyBook>> MAIL = new ConcurrentHashMap<>();
    /** Player → when their unlock list went stale (absent = fresh). */
    private static final Map<UUID, Long> UNLOCK_DIRTY_SINCE = new ConcurrentHashMap<>();
    private static final Map<UUID, MailPoll> POLLS = new ConcurrentHashMap<>();
    private static final Set<UUID> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> MAIL_IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static int tick = 0;

    /** One player's mail polling, this login. Server thread. */
    private static final class MailPoll {
        /** Every letter of theirs seen this login, by id. */
        final Map<Integer, ReplyBooks.ReplyBook> known = new HashMap<>();
        long lastPoll;
        long lastFull;
        /** Fetch the next page on the next pass, not in a minute. */
        boolean soon;
        /** The relay's {@code next} from the last page of the pass in progress; 0 starts a new pass. */
        int afterId;
        /** The peek digest at the last finished fetch; null until one. */
        String digest;
        /** The relay answered peek with 404 this login: skip peeking. */
        boolean noPeek;
    }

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

    /** Was this book one of the player's mail letters this login? */
    static boolean isKnownMail(UUID player, int bookId) {
        MailPoll p = POLLS.get(player);
        if (p != null && p.known.containsKey(bookId)) return true;
        for (ReplyBooks.ReplyBook r : mail(player)) {
            if (r.id() == bookId) return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (++tick % TICK_PERIOD != 0) return;
        MinecraftServer server = event.getServer();
        long now = System.currentTimeMillis();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ReplyMail.expireTransit(player.getUUID());
        }
        if (!ReplyRelay.fetchesEnabled()) {
            if (ReplyRelay.SUPPORT.claimProbe(now)) ReplyRelay.probe();
            if (!ReplyRelay.fetchesEnabled()) return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            refreshUnlocked(player, now);
            refreshMail(server, player, now);
        }
    }

    private static void refreshUnlocked(ServerPlayer player, long now) {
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
                    else UNLOCK_DIRTY_SINCE.putIfAbsent(id, System.currentTimeMillis()); // try again
                });
    }

    private static void refreshMail(MinecraftServer server, ServerPlayer player, long now) {
        UUID id = player.getUUID();
        if (!NetworkConsentMirror.isGranted(player)) {
            MAIL.remove(id);
            return;
        }
        if (!ReplyMail.GATE.open(id, now)) return;
        MailPoll poll = POLLS.computeIfAbsent(id, k -> new MailPoll());
        boolean full = poll.lastFull == 0 || now - poll.lastFull >= MAIL_FULL_MS;
        if (!full && !poll.soon && now - poll.lastPoll < MAIL_INTERVAL_MS) return;
        if (full) poll.afterId = 0;
        if (!MAIL_IN_FLIGHT.add(id)) return;
        poll.lastPoll = now;
        poll.soon = false;
        if (full) poll.lastFull = now;

        boolean kid = ContentModeMirror.isKid(player);
        boolean politicalAllowed = !PoliticalFilterMirror.isEnabled(player);
        String uuid = id.toString().replace("-", "");
        long gen = ReplyMail.GATE.generation(id);
        if (poll.afterId > 0 || poll.noPeek) { // mid-pass, or a relay without peek
            fetchMail(server, player, poll, full, uuid, kid, politicalAllowed, gen, null);
            return;
        }
        // Peek first; a plain poll then downloads only when the player's mail changed. A full refresh
        // always downloads, and records the digest for the polls after it.
        ReplyRelay.peekMail(uuid, kid, politicalAllowed).whenComplete((peek, err) -> server.execute(() -> {
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            MailPoll current = POLLS.get(id);
            if (online == null || current == null || ReplyMail.GATE.generation(id) != gen) {
                MAIL_IN_FLIGHT.remove(id);
                return;
            }
            if (peek != null && !peek.supported()) current.noPeek = true;
            if (!full && peek != null && peek.supported() && peek.digest().equals(current.digest)) {
                MAIL_IN_FLIGHT.remove(id); // nothing changed: no download
                return;
            }
            fetchMail(server, online, current, full, uuid, kid, politicalAllowed, gen,
                peek != null && peek.supported() ? peek.digest() : null);
        }));
    }

    /** One mail page, then {@link #applyMail} on the server thread. Holds {@link #MAIL_IN_FLIGHT}. */
    private static void fetchMail(MinecraftServer server, ServerPlayer player, MailPoll poll, boolean full,
                                  String uuid, boolean kid, boolean politicalAllowed, long gen, String digest) {
        UUID id = player.getUUID();
        List<Integer> alsoHad = new ArrayList<>();
        for (ReplyBooks.ReplyBook r : poll.known.values()) {
            if (ReplyMail.had(player, r)) alsoHad.add(r.id());
        }
        if (!full) {
            // A poll asks only for what the server does not hold: letters waiting unheld, or travelling,
            // are not downloaded again.
            for (ReplyBooks.ReplyBook r : mail(id)) alsoHad.add(r.id());
            alsoHad.addAll(poll.known.keySet());
        }
        List<Integer> exclude = MailExclude.build(ReplyMail.held(id), alsoHad, MailExclude.MAX);
        int afterId = full ? 0 : poll.afterId;
        ReplyRelay.fetchMail(uuid, exclude, kid, politicalAllowed, afterId)
                .whenComplete((page, err) -> server.execute(() -> {
                    MAIL_IN_FLIGHT.remove(id);
                    ServerPlayer online = server.getPlayerList().getPlayer(id);
                    if (page == null || online == null || ReplyMail.GATE.generation(id) != gen) return;
                    MailPoll current = POLLS.get(id);
                    if (current == null) return;
                    applyMail(online, current, page, full && afterId == 0);
                    // A digest stands for a finished pass only: while pages remain (or a page held nothing
                    // new), the next poll must fetch, not compare.
                    current.digest = current.soon ? null : digest != null ? digest : current.digest;
                }));
    }

    /** A page of mail arrived for an online player, this login. Server thread. */
    private static void applyMail(ServerPlayer player, MailPoll poll, ReplyRelay.MailPage page, boolean full) {
        UUID id = player.getUUID();
        Map<Integer, ReplyBooks.ReplyBook> byId = new TreeMap<>();
        if (!full) {
            for (ReplyBooks.ReplyBook r : mail(id)) byId.put(r.id(), r);
        }
        boolean allHad = !page.books().isEmpty();
        for (ReplyBooks.ReplyBook r : page.books()) {
            byId.put(r.id(), r);
            poll.known.put(r.id(), r);
            if (!ReplyMail.had(player, r)) allHad = false;
        }
        // Letters held for good need no place in the cache (the known table still names them as mail).
        Set<Integer> held = ReplyMail.held(id);
        byId.values().removeIf(r -> held.contains(r.id()));
        List<ReplyBooks.ReplyBook> fresh = List.copyOf(byId.values());
        List<ReplyBooks.ReplyBook> old = MAIL.put(id, fresh);
        // The relay's cursor pages through ONE pass and is dropped at its end (never kept as a high-water
        // mark: a reply can be approved after higher ids exist). Without it, a page the player already had
        // in full still asks again soon; the exclude list then skips it.
        poll.afterId = page.next();
        poll.soon = page.next() > 0 || allHad;
        if (!sameIds(old, fresh)) ReplyMail.fireChanged(id);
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
        UUID id = event.getEntity().getUUID();
        clearPlayer(id);
        ReplyMail.login(id);
        markUnlockDirty(id);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        clearPlayer(event.getEntity().getUUID());
    }

    private static void clearPlayer(UUID id) {
        UNLOCKED.remove(id);
        MAIL.remove(id);
        UNLOCK_DIRTY_SINCE.remove(id);
        POLLS.remove(id);
        ReplyMail.forget(id);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        UNLOCKED.clear();
        MAIL.clear();
        UNLOCK_DIRTY_SINCE.clear();
        POLLS.clear();
        IN_FLIGHT.clear();
        MAIL_IN_FLIGHT.clear();
        ReplyBooks.clear();
        ReplyMail.clearAll();
    }
}
