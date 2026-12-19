package games.brennan.dungeontrain.client.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.builder.relay.RelayOwnerProof;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.relay.RelayTarget;
import games.brennan.dungeontrain.net.relay.RequestProof;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The relay half of the Public posts switch ({@code ClientDisplayConfig.isPublicPosts()}).
 *
 * <ul>
 *   <li>{@code POST /public-posts {uuid, on, off}} tells the relay whether this player's photos and deaths may
 *       be posted, and which platforms they keep off ({@link SocialSwitches}): it skips an opted-out player's story candidates and drops their death and photo posts
 *       to Discord, which also covers someone else tributing their photo while they are offline. Sent on
 *       every login as well as on a change, so the relay always holds this player's real setting even if
 *       someone else wrote to it. Turning a platform back on needs this account's owner proof ({@link SwitchSync}).</li>
 *   <li>{@code GET /public-posts/platforms} lists where we can't stream until we have more followers.</li>
 *   <li>{@code GET /public-posts/featured?reels=1&uuid=} lists this player's stories and Daily Reels that posted and that they
 *       have not been told about; {@code POST /public-posts/featured/ack {uuid, ids}} marks them told.</li>
 * </ul>
 *
 * <p>Nothing is sent without the internet connection consent. An older relay answers 404, which is
 * treated as "nothing to do". All calls resolve off-thread and never throw.</p>
 */
public final class PublicPostsRelay {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final HttpClient HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8))
        .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    static final String SET_PATH = "/public-posts";
    static final String PLATFORMS_PATH = "/public-posts/platforms";
    static final String FEATURED_PATH = "/public-posts/featured";
    static final String ACK_PATH = "/public-posts/featured/ack";

    /** One platform a story went to, and the link to it there. */
    public record Link(String platform, String url) {}

    /** One story that posted: what it showed, and every platform it went to, in order. Never empty. */
    public record Featured(String id, String kind, List<Link> links,
                           @Nullable Integer carriage, @Nullable String title) {
        public Featured {
            links = List.copyOf(links);
        }

        public boolean isDeath() {
            return "death".equals(kind);
        }

        /** A Daily Reel with this player's stream in it. */
        public boolean isReel() {
            return "reel".equals(kind);
        }
    }

    private PublicPostsRelay() {}

    /** One send at a time, so quick clicks can't reach the relay out of order; a change meanwhile is sent after it. */
    private static final AtomicBoolean SENDING = new AtomicBoolean();
    private static final AtomicBoolean CHANGED = new AtomicBoolean();
    /** The platform switches the player turned back on here that the relay hasn't heard of yet. */
    private static final Set<String> TURNED_ON = ConcurrentHashMap.newKeySet();

    /** Send the current switches to the relay and take over any it has off ({@link SwitchSync}). Fire and forget. */
    public static void syncNow() {
        CHANGED.set(true);
        sendIfChanged();
    }

    /** The player flipped the platform switch {@code key} ({@link SocialPlatform#key}), already saved: tell the relay. */
    public static void platformSwitched(String key, boolean on) {
        if (on) TURNED_ON.add(key);
        else TURNED_ON.remove(key);
        syncNow();
    }

    private static void sendIfChanged() {
        if (!SENDING.compareAndSet(false, true)) return;
        CompletableFuture<SwitchSync.Result> sent;
        Set<String> turnedOn = Set.copyOf(TURNED_ON);
        try {
            String uuid = ownUuid();
            if (!CHANGED.getAndSet(false) || uuid == null) {
                SENDING.set(false);
                return;
            }
            String base = RelayTarget.live();
            sent = SwitchSync.run(uuid, ClientDisplayConfig.isPublicPosts(), ClientDisplayConfig.socialsOff(), turnedOn,
                body -> ask(SET_PATH, body), body -> askProven(uuid, base, body));
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] public-posts switches not sent: {}", e.toString());
            SENDING.set(false);
            return;
        }
        // On the game's own thread, where the switches are flipped.
        sent.whenCompleteAsync((result, t) -> {
            SENDING.set(false);
            if (CHANGED.get()) {
                sendIfChanged();
            } else if (result != null && result.relayOff() != null) {
                TURNED_ON.removeAll(turnedOn);
                takeOver(result);
            }
        }, Minecraft.getInstance());
    }

    /** Show what the relay has off as off here, and say so when it is a switch the player just turned on. */
    private static void takeOver(SwitchSync.Result result) {
        Set<String> off = new LinkedHashSet<>(ClientDisplayConfig.socialsOff());
        off.addAll(result.relayOff());
        ClientDisplayConfig.setSocialsOff(List.copyOf(off));
        if (result.refused()) {
            SystemToast.add(Minecraft.getInstance().getToasts(), SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                Component.translatable("gui.dungeontrain.options.socials.unproven"),
                Component.translatable("gui.dungeontrain.options.socials.unproven.hint"));
        }
    }

    /** {@code body} with this account's owner proof; an empty answer when there is none to give. */
    private static CompletableFuture<String> askProven(String uuid, String base, JsonObject body) {
        UUID player = UUID.fromString(uuid.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5"));
        return RequestProof.obtain(player, base).thenCompose(proof -> {
            if (proof == null) return CompletableFuture.completedFuture("");
            JsonObject proven = body.deepCopy();
            proven.addProperty("name", proof.name());
            proven.addProperty("serverId", proof.serverId());
            return ask(SET_PATH, proven).thenApply(answer -> {
                if (needsProof(answer)) RelayOwnerProof.forgetRefused(base, player, proof.serverId());
                return answer;
            });
        });
    }

    /** Whether the relay did not take the proof it was given. Never throws. */
    static boolean needsProof(String answer) {
        try {
            JsonElement root = JsonParser.parseString(answer);
            JsonElement flag = root.isJsonObject() ? root.getAsJsonObject().get("needsProof") : null;
            return flag != null && flag.isJsonPrimitive() && flag.getAsBoolean();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Ask which platforms are waiting on followers, once a session; a failed try is made again next time. */
    public static void fetchWaiting() {
        if (SocialSwitches.waitingKnown() || ownUuid() == null) return;
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(RelayTarget.live() + PLATFORMS_PATH)).timeout(REQUEST_TIMEOUT).GET().build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .thenAccept(r -> {
                    if (r.statusCode() == 200) SocialSwitches.setWaiting(parseWaiting(r.body()));
                })
                .exceptionally(t -> {
                    LOGGER.debug("[DungeonTrain] public-posts platforms fetch failed: {}", t.toString());
                    return null;
                });
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] public-posts platforms fetch failed: {}", e.toString());
        }
    }

    /** The {@code waiting} list of the platforms answer, or null when it can't be read. Pure. */
    @Nullable
    static List<String> parseWaiting(String body) {
        try {
            List<String> out = new ArrayList<>();
            JsonParser.parseString(body).getAsJsonObject().getAsJsonArray("waiting").forEach(e -> out.add(e.getAsString()));
            return out;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** This player's un-told stories; empty on any failure, without consent, or with the switch off. */
    public static CompletableFuture<List<Featured>> fetchFeatured() {
        String uuid = ownUuid();
        if (uuid == null || !ClientDisplayConfig.isPublicPosts()) return CompletableFuture.completedFuture(List.of());
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(RelayTarget.live() + FEATURED_PATH + "?reels=1&uuid=" + uuid))
                .timeout(REQUEST_TIMEOUT)
                .GET()
                .build();
            return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .thenApply(r -> r.statusCode() == 200 ? parseFeatured(r.body()) : List.<Featured>of())
                .exceptionally(t -> {
                    LOGGER.debug("[DungeonTrain] public-posts featured fetch failed: {}", t.toString());
                    return List.of();
                });
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] public-posts featured fetch failed: {}", e.toString());
            return CompletableFuture.completedFuture(List.of());
        }
    }

    /** Mark these stories told, so they are not shown again. Fire and forget. */
    public static void ack(Collection<String> ids) {
        String uuid = ownUuid();
        if (uuid == null || ids.isEmpty()) return;
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        JsonArray arr = new JsonArray();
        ids.forEach(arr::add);
        body.add("ids", arr);
        post(ACK_PATH, body).exceptionally(t -> null);
    }

    /**
     * The {@code /featured} body's items, skipping any without an id or a usable https link. Each item's
     * {@code links} list wins; an item without one falls back to its single {@code platform}/{@code url}. Pure.
     */
    static List<Featured> parseFeatured(String body) {
        List<Featured> out = new ArrayList<>();
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject() || !root.getAsJsonObject().has("items")) return out;
            for (JsonElement e : root.getAsJsonObject().getAsJsonArray("items")) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                String id = str(o, "id");
                List<Link> links = links(o);
                if (id == null || links.isEmpty()) continue;
                Integer carriage = o.has("carriage") && o.get("carriage").isJsonPrimitive()
                    && o.get("carriage").getAsJsonPrimitive().isNumber() ? o.get("carriage").getAsInt() : null;
                out.add(new Featured(id, str(o, "kind"), links, carriage, str(o, "title")));
            }
        } catch (RuntimeException ex) {
            LOGGER.debug("[DungeonTrain] public-posts featured body unreadable: {}", ex.toString());
        }
        return out;
    }

    /** An item's usable links: its {@code links} list, else its single platform/url. https only. */
    private static List<Link> links(JsonObject o) {
        List<Link> out = new ArrayList<>();
        if (o.has("links") && o.get("links").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("links")) {
                if (e.isJsonObject()) addLink(out, str(e.getAsJsonObject(), "platform"), str(e.getAsJsonObject(), "url"));
            }
        }
        if (out.isEmpty()) addLink(out, str(o, "platform"), str(o, "url"));
        return out;
    }

    private static void addLink(List<Link> out, @Nullable String platform, @Nullable String url) {
        if (url != null && url.startsWith("https://")) out.add(new Link(platform == null ? "" : platform, url));
    }

    @Nullable
    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive()) return null;
        String s = e.getAsString();
        return s.isBlank() ? null : s;
    }

    private static CompletableFuture<Void> post(String path, JsonObject body) {
        return ask(path, body).thenAccept(answer -> { });
    }

    /** POST {@code body}; completes with the answer's text, or an empty one on any failure. */
    private static CompletableFuture<String> ask(String path, JsonObject body) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(RelayTarget.live() + path))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
            return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .thenApply(r -> {
                    if (r.statusCode() / 100 == 2) return r.body();
                    LOGGER.debug("[DungeonTrain] public-posts {} answered {}", path, r.statusCode());
                    return "";
                })
                .exceptionally(t -> {
                    LOGGER.debug("[DungeonTrain] public-posts {} failed: {}", path, t.toString());
                    return "";
                });
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] public-posts {} failed: {}", path, e.toString());
            return CompletableFuture.completedFuture("");
        }
    }

    /** This player's uuid without dashes, or null without the internet connection consent. */
    @Nullable
    private static String ownUuid() {
        Minecraft mc = Minecraft.getInstance();
        UUID uuid = mc != null && mc.getUser() != null ? mc.getUser().getProfileId() : null;
        if (uuid == null || !DiscordPresenceClientConfig.isGranted()) return null;
        return uuid.toString().replace("-", "");
    }
}
