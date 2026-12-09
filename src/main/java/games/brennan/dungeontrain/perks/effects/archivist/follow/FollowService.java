package games.brennan.dungeontrain.perks.effects.archivist.follow;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.PerksGate;
import games.brennan.dungeontrain.perks.effects.archivist.ArchivistPerks;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Favourite Author on the server: keeps each player's follows mirrored from the relay, runs the
 * menu's and the Follow buttons' requests, and answers what the book and photo picks need.
 *
 * <p>Follows are kept whatever the perk's rank (Free Play, a death, perks switched off): only the
 * picks read the rank. A new follow needs a free active point ({@link FavouriteAuthor#canFollowMore}). A player who has not given network consent sends nothing to the relay, so
 * their list stays as it was and lookups answer {@link FollowsSyncPacket.Lookup#UNREACHABLE}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class FollowService {

    /** Minecraft player names: what the relay can look up, so nothing else is sent. */
    static final Pattern PLAYER_NAME = Pattern.compile("^[A-Za-z0-9_]{1,16}$");
    /** How often an online player's list is re-read from the relay (its `exhausted` flags move). */
    private static final int REFRESH_TICKS = 20 * 60 * 5;
    /** Least time between two of one player's follow requests. */
    private static final long REQUEST_GAP_MS = 750;
    /** Least time between two of one player's list reads (menu opens, consent changes). */
    static final long REFRESH_GAP_MS = 5_000;

    private record LookupState(String name, FollowsSyncPacket.Lookup state) {}

    private static final Map<UUID, LookupState> LOOKUPS = new ConcurrentHashMap<>();
    /** One follow call in flight per player, {@link #REQUEST_GAP_MS} apart. */
    private static final RelayRequestGate FOLLOW_GATE = new RelayRequestGate(REQUEST_GAP_MS, System::currentTimeMillis);
    /** One list read in flight per player, {@link #REFRESH_GAP_MS} apart. */
    private static final RelayRequestGate REFRESH_GATE = new RelayRequestGate(REFRESH_GAP_MS, System::currentTimeMillis);
    private static int ticks;

    private FollowService() {}

    // ---------------- reads ----------------

    public static AuthorFollows follows(ServerPlayer player) {
        return player.getData(ModDataAttachments.PERK_FOLLOWS.get());
    }

    public static FollowFinds finds(ServerPlayer player) {
        return player.getData(ModDataAttachments.PERK_FOLLOW_FINDS.get());
    }

    public static int rank(ServerPlayer player) {
        return Perks.rank(player, ArchivistPerks.FAV_AUTHOR);
    }

    /** Active follows' tokens that still have something unread; empty without the perk. */
    public static List<String> findableTokens(ServerPlayer player) {
        int rank = rank(player);
        return rank <= 0 ? List.of() : follows(player).findableTokens(rank);
    }

    /** Active follows' tokens; empty without the perk. */
    public static List<String> activeTokens(ServerPlayer player) {
        int rank = rank(player);
        return rank <= 0 ? List.of() : follows(player).activeTokens(rank);
    }

    /** The chance a book or framed photo is from an active followed author; 0 without the perk. */
    public static double share(ServerPlayer player) {
        int rank = rank(player);
        if (rank <= 0) return 0;
        return FavouriteAuthor.share(FavouriteAuthor.activeCount(follows(player).follows().size(), rank));
    }

    /**
     * {@code player} found a community book or photo by {@code token} (blank for an item with none) from
     * the player named {@code name}. Counts it for this life and offers the name to the Follow box.
     */
    public static void recordFound(ServerPlayer player, String token, String name) {
        if (player == null) return;
        if ((token == null || token.isBlank()) && (name == null || name.isBlank())) return;
        if (name != null && name.equalsIgnoreCase(player.getScoreboardName())) return;
        String cleanName = name != null && PLAYER_NAME.matcher(name).matches() ? name : "";
        player.setData(ModDataAttachments.PERK_FOLLOW_FINDS.get(), finds(player).found(token, cleanName));
        if (token != null && follows(player).follows(token)) sync(player);
    }

    // ---------------- requests ----------------

    static void request(ServerPlayer player, FollowRequestPacket.Op op, String value) {
        // Perks off (a normal world while perks are unlaunched): nothing here is reachable, so nothing is sent.
        if (!PerksGate.isOn(player)) return;
        switch (op) {
            case REFRESH -> {
                // The menu's own reread needs the perk; without it the held list is synced as it is.
                if (rank(player) > 0) refresh(player);
                else sync(player);
            }
            case DISMISS -> {
                LOOKUPS.remove(player.getUUID());
                sync(player);
            }
            case UNFOLLOW -> unfollow(player, value);
            case FOLLOW_NAME -> {
                if (!PLAYER_NAME.matcher(value).matches()) {
                    lookup(player, value, FollowsSyncPacket.Lookup.NOT_FOUND);
                    return;
                }
                follow(player, FollowsRelay.By.NAME, value, value);
            }
            case FOLLOW_BOOK, FOLLOW_PHOTO -> {
                int id;
                try {
                    id = Integer.parseInt(value);
                } catch (NumberFormatException e) {
                    return;
                }
                if (id <= 0) return;
                follow(player, op == FollowRequestPacket.Op.FOLLOW_BOOK ? FollowsRelay.By.BOOK : FollowsRelay.By.PHOTO,
                    Integer.toString(id), "");
            }
        }
    }

    /** Whether {@code player} has an active point free for one more follow. */
    public static boolean canFollowMore(ServerPlayer player) {
        return FavouriteAuthor.canFollowMore(follows(player).follows().size(), rank(player));
    }

    private static void follow(ServerPlayer player, FollowsRelay.By by, String value, String shownName) {
        // Every follow needs an active point: a stale client button is answered with a fresh sync.
        if (!canFollowMore(player)) {
            sync(player);
            return;
        }
        if (!NetworkConsentMirror.isGranted(player)) {
            lookup(player, shownName, FollowsSyncPacket.Lookup.UNREACHABLE);
            return;
        }
        UUID id = player.getUUID();
        if (!FOLLOW_GATE.tryStart(id)) return;
        lookup(player, shownName, FollowsSyncPacket.Lookup.PENDING);
        MinecraftServer server = player.getServer();
        FollowsRelay.add(id, by, value, result -> releaseThen(FOLLOW_GATE, id, server, () -> {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) return;
            if (!result.answered()) {
                lookup(p, shownName, FollowsSyncPacket.Lookup.UNREACHABLE);
            } else if (result.follow().isEmpty()) {
                lookup(p, shownName, FollowsSyncPacket.Lookup.NOT_FOUND);
            } else {
                AuthorFollows.Follow f = result.follow().get();
                if (!follows(p).follows(f.token()) && !canFollowMore(p)) {
                    // Another follow (or a point taken out) filled the slot while this one was asked: undo it.
                    FollowsRelay.remove(id, f.token(), ok -> { });
                    lookup(p, "", FollowsSyncPacket.Lookup.NONE);
                    return;
                }
                p.setData(ModDataAttachments.PERK_FOLLOWS.get(), follows(p).with(f));
                lookup(p, f.name(), FollowsSyncPacket.Lookup.FOUND);
            }
        }));
    }

    /** Frees the player's slot on the HTTP thread, so a stopping server cannot strand it, then runs on the server. */
    private static void releaseThen(RelayRequestGate gate, UUID id, MinecraftServer server, Runnable then) {
        gate.release(id);
        server.execute(then);
    }

    private static void unfollow(ServerPlayer player, String token) {
        if (token.isBlank() || !follows(player).follows(token)) return;
        // Off the list at once; the relay catches up (a refresh would bring it back only if the call failed).
        player.setData(ModDataAttachments.PERK_FOLLOWS.get(), follows(player).without(token));
        sync(player);
        if (NetworkConsentMirror.isGranted(player)) FollowsRelay.remove(player.getUUID(), token, ok -> { });
    }

    private static void lookup(ServerPlayer player, String name, FollowsSyncPacket.Lookup state) {
        LOOKUPS.put(player.getUUID(), new LookupState(name == null ? "" : name, state));
        sync(player);
    }

    /**
     * Re-read the list from the relay, then sync. Without consent, sync what is held. Called on login
     * (consent is usually not known yet then), again when the client's consent arrives, and every few minutes.
     * The relay is read at most once per {@link #REFRESH_GAP_MS} and one read at a time per player; otherwise
     * what is held is synced as it is.
     */
    public static void refresh(ServerPlayer player) {
        // Perks off: no relay call, nothing to show.
        if (!PerksGate.isOn(player)) return;
        sync(player);
        if (!NetworkConsentMirror.isGranted(player)) return;
        UUID id = player.getUUID();
        if (!REFRESH_GATE.tryStart(id)) return;
        MinecraftServer server = player.getServer();
        try {
            FollowsRelay.list(id, list -> {
                REFRESH_GATE.release(id);
                server.execute(() -> {
                    ServerPlayer p = server.getPlayerList().getPlayer(id);
                    if (p == null || list.isEmpty()) return;
                    p.setData(ModDataAttachments.PERK_FOLLOWS.get(), new AuthorFollows(list.get()));
                    sync(p);
                });
            });
        } catch (RuntimeException e) {
            REFRESH_GATE.release(id);
            throw e;
        }
    }

    /** Send {@code player} their follows, finds and last lookup. */
    public static void sync(ServerPlayer player) {
        FollowFinds finds = finds(player);
        List<FollowsSyncPacket.Row> rows = follows(player).follows().stream()
            .map(f -> new FollowsSyncPacket.Row(f.token(), f.name(), f.exhausted(), finds.count(f.token())))
            .toList();
        LookupState l = LOOKUPS.getOrDefault(player.getUUID(), new LookupState("", FollowsSyncPacket.Lookup.NONE));
        DungeonTrainNet.sendTo(player, new FollowsSyncPacket(rows, finds.suggestions(""), l.name(), l.state()));
    }

    // ---------------- events ----------------

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) refresh(player);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && PerksGate.isOn(player)) sync(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LOOKUPS.remove(event.getEntity().getUUID());
        FOLLOW_GATE.forget(event.getEntity().getUUID());
        REFRESH_GATE.forget(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        LOOKUPS.clear();
        FOLLOW_GATE.clear();
        REFRESH_GATE.clear();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (++ticks < REFRESH_TICKS) return;
        ticks = 0;
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            if (!follows(player).isEmpty()) refresh(player);
        }
    }
}
