package games.brennan.dungeontrain.narrative;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.net.relay.LiveFeedClient;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Honour;
import games.brennan.dungeontrain.net.relay.RelayConnection;
import games.brennan.dungeontrain.net.relay.RelayOutbox;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * The books of flowers each online player is owed: one per death the Live chat told and someone planted a flower for,
 * owed to whoever died and to everyone who planted. The relay keeps the flowers (the dead player has left the chat, and
 * is often in a new world by the time they come) and offers a book five minutes after the death; it lies in a memorial
 * room on the train ({@code train.memorial.MemorialRooms}).
 *
 * <p>Asked once a minute, only for {@link #ASK_MS} after a login, a death or a planted flower: no book can become ready later than that.
 * Only with the player's network consent, never in Kid mode. Reads are from memory; nothing waits on the network, and
 * an older relay's 404 just means no books. A book is handed over once: latched on this computer
 * ({@link PlayerPlayedMarker}) and, through the outbox, on the relay.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class FlowerTributePool {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final long POLL_MS = 60_000L;
    /** The relay's five minutes, the flowers still coming after it, and a late poll. */
    static final long ASK_MS = 12L * 60_000L;
    private static final int TICK_PERIOD = 20;
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private static final RelayConnection RELAY = new RelayConnection("flower tributes", () -> HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8))
        .build());

    /**
     * One book: {@code name} died at {@code ts}, told as {@code text} (English) or {@code message} (component JSON,
     * null when the relay had none), and these flowers were planted for them, oldest first. {@code streamer}: they were
     * on air, not watching.
     */
    public record Book(int id, long ts, String name, String text, @Nullable String message, List<Honour> flowers,
                       boolean streamer) {
        public Book(int id, long ts, String name, String text, @Nullable String message, List<Honour> flowers) {
            this(id, ts, name, text, message, flowers, false);
        }

        public Book {
            flowers = List.copyOf(flowers);
        }

        /** Names this book on this computer: a relay id alone could be another relay's. */
        public String latch() {
            return id + "@" + ts;
        }
    }

    /** One login. {@code books} is replaced whole, from the fetch thread or the server's. */
    private static final class Session {
        long askUntil;
        long lastPoll;
        volatile boolean inFlight;
        volatile List<Book> books = List.of();

        Session(long now) {
            askUntil = now + ASK_MS;
        }
    }

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();

    /** Ids from here up are dev test books: latched nowhere. */
    private static final int DEV_STUB_ID_BASE = 2_000_000_000;
    private static final AtomicInteger NEXT_DEV_STUB = new AtomicInteger(DEV_STUB_ID_BASE);

    private FlowerTributePool() {}

    /** The books waiting for this player, oldest death first. */
    public static List<Book> waiting(UUID player) {
        Session s = SESSIONS.get(player);
        return s == null ? List.of() : s.books;
    }

    /** The player has book {@code id}: never offer it again. Ignores an id that is not waiting. */
    public static void taken(UUID player, int id) {
        Session s = SESSIONS.get(player);
        if (s == null) return;
        Book book = s.books.stream().filter(b -> b.id() == id).findFirst().orElse(null);
        if (book == null) return;
        if (id < DEV_STUB_ID_BASE) {
            PlayerPlayedMarker.markFlowerBookTaken(player, book.latch());
            JsonObject body = new JsonObject();
            body.addProperty("uuid", player.toString());
            body.addProperty("id", id);
            RelayOutbox.get().enqueue("/live/chat/tributes/taken", body.toString());
        }
        synchronized (s) {
            s.books = s.books.stream().filter(b -> b.id() != id).toList();
        }
    }

    private static final String[][] DEV_FLOWERS =
        {{"Poppy", "poppy"}, {"Allium", "allium"}, {"Sunflower", "sunflower"}, {"Oxeye Daisy", "oxeye_daisy"}};
    private static final String[][] DEV_MUSHROOMS =
        {{"Red Mushroom", "red_mushroom"}, {"Brown Mushroom", "brown_mushroom"}, {"Crimson Fungus", "crimson_fungus"}};

    /** Dev builds: queue a made-up book with {@code flowers} flowers and {@code mushrooms} mushrooms after them. */
    public static int addDevStub(ServerPlayer player, int flowers, int mushrooms) {
        Session s = SESSIONS.computeIfAbsent(player.getUUID(), k -> new Session(System.currentTimeMillis()));
        String me = player.getGameProfile().getName();
        String[] names = {"Alice", "Steve", "Maya", "LongestNameEver1"};
        List<Honour> planted = new ArrayList<>();
        for (int i = 0; i < flowers + mushrooms; i++) {
            String[][] kinds = i < flowers ? DEV_FLOWERS : DEV_MUSHROOMS;
            String[] kind = kinds[i % kinds.length];
            planted.add(new Honour(names[i % names.length], me, kind[0], "block.minecraft." + kind[1], i % 3, i % 7));
        }
        Book book = new Book(NEXT_DEV_STUB.getAndIncrement(), System.currentTimeMillis(), me, me + " drowned",
            "{\"translate\":\"death.attack.drown\",\"with\":[\"" + me + "\"]}", planted);
        synchronized (s) {
            List<Book> next = new ArrayList<>(s.books);
            next.add(book);
            s.books = List.copyOf(next);
        }
        return waiting(player.getUUID()).size();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        SESSIONS.put(event.getEntity().getUUID(), new Session(System.currentTimeMillis()));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SESSIONS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SESSIONS.clear();
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        mayBecomeOwed(player.getUUID());
    }

    /** {@code player} died, or planted a flower that may be for somebody who did: ask for a while longer. */
    public static void mayBecomeOwed(UUID player) {
        Session s = SESSIONS.get(player);
        if (s != null) s.askUntil = System.currentTimeMillis() + ASK_MS;
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % TICK_PERIOD != 0) return;
        long now = System.currentTimeMillis();
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            Session s = SESSIONS.get(player.getUUID());
            if (s == null || !due(now, s.askUntil, s.lastPoll) || s.inFlight) continue;
            if (!NetworkConsentMirror.isGranted(player)) continue;
            if (ContentModeMirror.isKid(player)) {
                s.books = List.of();
                continue;
            }
            s.lastPoll = now;
            fetch(player.getUUID(), s);
        }
    }

    /** Pure: still worth asking, and not asked in the last minute. */
    static boolean due(long now, long askUntil, long lastPoll) {
        return now <= askUntil && now - lastPoll >= POLL_MS;
    }

    private static void fetch(UUID player, Session s) {
        HttpRequest req;
        try {
            req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + "/live/chat/tributes?planted=1&uuid=" + player))
                .timeout(TIMEOUT).header("Accept", "application/json").GET().build();
        } catch (IllegalArgumentException e) {
            LOGGER.debug("[DungeonTrain] flower tributes: bad relay address ({})", e.toString());
            return;
        }
        s.inFlight = true;
        RELAY.sendAsync(req, true).whenComplete((resp, err) -> {
            try {
                if (err != null || resp.statusCode() != 200) {
                    LOGGER.debug("[DungeonTrain] flower tributes: no answer ({})", err != null ? err.toString() : "HTTP " + resp.statusCode());
                    return;
                }
                List<Book> books = parse(resp.body());
                if (books == null) return;
                synchronized (s) {
                    // Read here, not before: a book handed over while this was in flight is latched by now.
                    Set<String> had = books.isEmpty() ? Set.of() : PlayerPlayedMarker.flowerBooksTaken(player);
                    s.books = Stream.concat(books.stream().filter(b -> !had.contains(b.latch())),
                        s.books.stream().filter(b -> b.id() >= DEV_STUB_ID_BASE)).toList();
                }
                if (!s.books.isEmpty()) LOGGER.info("[DungeonTrain] flower tributes: {} book(s) waiting for {}", s.books.size(), player);
            } catch (RuntimeException e) {
                LOGGER.debug("[DungeonTrain] flower tributes: unreadable answer ({})", e.toString());
            } finally {
                s.inFlight = false;
            }
        });
    }

    /** The relay's answer, or null when it is not one. A book or flower that does not read is left out. */
    @Nullable
    static List<Book> parse(String body) {
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject() || !root.getAsJsonObject().has("books") || !root.getAsJsonObject().get("books").isJsonArray()) return null;
        List<Book> out = new ArrayList<>();
        for (JsonElement el : root.getAsJsonObject().getAsJsonArray("books")) {
            try {
                Book book = parseBook(el.getAsJsonObject());
                if (book != null) out.add(book);
            } catch (RuntimeException e) {
                LOGGER.debug("[DungeonTrain] flower tributes: a book did not read ({})", e.toString());
            }
        }
        return List.copyOf(out);
    }

    @Nullable
    private static Book parseBook(JsonObject o) {
        int id = o.get("id").getAsInt();
        String name = BookSafeText.sanitizeAndClampName(o.get("name").getAsString(), BookFactory.MAX_TITLE_CHARS);
        if (id <= 0 || id >= DEV_STUB_ID_BASE || name.isBlank()) return null;
        List<Honour> flowers = new ArrayList<>();
        for (JsonElement el : o.getAsJsonArray("flowers")) {
            if (!el.isJsonObject()) continue;
            JsonObject f = el.getAsJsonObject().deepCopy();
            f.addProperty("target", name);
            Honour h = LiveFeedClient.readHonour(f);
            if (h != null) flowers.add(h);
        }
        if (flowers.isEmpty()) return null;
        String text = o.has("text") ? BookSafeText.sanitizeName(o.get("text").getAsString()) : "";
        String message = o.has("message") && o.get("message").isJsonObject() ? o.get("message").toString() : null;
        boolean streamer = o.has("streamer") && o.get("streamer").isJsonPrimitive() && o.get("streamer").getAsBoolean();
        return new Book(id, o.get("ts").getAsLong(), name, text, message, flowers, streamer);
    }
}
