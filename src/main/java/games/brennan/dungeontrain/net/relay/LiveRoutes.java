package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The Live Feed's routes around Cloudflare: where a client that cannot reach Cloudflare fetches and uploads the
 * stream instead. Every stream byte normally goes through Cloudflare (playlists on {@value #PLAY_HOST}, segments
 * on {@value #LIVE_HOST}, uploads to an R2 endpoint); the relay advertises fallbacks as {@code routes: [{id, base}]}
 * on its status and presign replies, and {@code LiveRoutePicker} chooses one. This class is the pure part: which
 * advertised bases are acceptable, and how a Cloudflare URL maps onto one.
 *
 * <p>The path layout, the same on every route (dp-relay {@code live-routes.js}):</p>
 * <pre>
 *   https://play.dungeon.training/main/…          → &lt;base&gt;/p/main/…     (GET, the playlist host)
 *   https://live.dungeon.training/main/…          → &lt;base&gt;/l/main/…     (GET, R2's public base)
 *   https://&lt;acct&gt;.r2.cloudflarestorage.com/…   → &lt;base&gt;/r2/…         (PUT, path and query untouched)
 *   https://play.dungeon.training/up/…            → &lt;base&gt;/pl/up/…      (PUT, a signed playlist)
 * </pre>
 *
 * <p>A base is only followed when it names a host this jar knows ({@link #acceptableBase}): the relay's reply cannot
 * point a viewer's ffmpeg or a streamer's uploads anywhere else. A URL this class does not recognise is returned
 * unchanged.</p>
 */
public final class LiveRoutes {

    /** The route that is no fallback at all: the URLs as the relay gave them. */
    public static final String CLOUDFLARE = "cloudflare";
    static final String PLAY_HOST = "play.dungeon.training";
    static final String LIVE_HOST = "live.dungeon.training";
    static final String R2_SUFFIX = ".r2.cloudflarestorage.com";
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9-]{0,15}");
    private static final int MAX_ROUTES = 4;

    /** A fallback route: its relay id and the base every rewritten URL starts with (no trailing slash). */
    public record Route(String id, String base) {}

    /** One host (and port, -1 = default) a route base may name, with the base's exact path. */
    private record Allowed(String host, int port, String path) {}

    private static final List<Allowed> ALLOWED = List.of(
        new Allowed("cn-play.dungeon.training", 8443, ""),
        new Allowed("dungeon.training", -1, "/live-cn"));

    /** The routes the relay advertised last; null until a reply has said anything. Read by LiveRoutePicker. */
    private static volatile List<Route> advertised;

    private LiveRoutes() {}

    /** The routes the relay's last OK status or presign reply advertised (empty: none, the off switch); null before any. */
    @Nullable
    public static List<Route> advertised() {
        return advertised;
    }

    /** Record the {@code routes} of an OK relay reply: a reply without them turns every fallback off. */
    static void noteReply(LiveFeedClient.Result r, boolean allowLoopback) {
        if (r == null || !r.ok()) return;
        advertised = parse(r.body(), allowLoopback);
    }

    /** Tests only. */
    public static void resetAdvertised(@Nullable List<Route> routes) {
        advertised = routes == null ? null : List.copyOf(routes);
    }

    /** The acceptable {@code routes} of a relay reply body, in order, ids unique, at most {@value #MAX_ROUTES}. */
    public static List<Route> parse(@Nullable JsonObject body, boolean allowLoopback) {
        if (body == null || !body.has("routes") || !body.get("routes").isJsonArray()) return List.of();
        List<Route> out = new ArrayList<>();
        for (JsonElement e : body.getAsJsonArray("routes")) {
            if (out.size() >= MAX_ROUTES) break;
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            String id = string(o, "id");
            String base = string(o, "base");
            if (id == null || base == null || !ID.matcher(id).matches() || CLOUDFLARE.equals(id)) continue;
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            if (!acceptableBase(base, allowLoopback)) continue;
            String finalId = id;
            if (out.stream().anyMatch(r -> r.id().equals(finalId))) continue;
            out.add(new Route(id, base));
        }
        return List.copyOf(out);
    }

    @Nullable
    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString().trim() : null;
    }

    /**
     * A base this jar will send stream traffic to: https to one of the known hosts on its exact port and path, no
     * user info, query or fragment. {@code allowLoopback} (dev builds) also lets in http on this machine, for a
     * local stand-in.
     */
    public static boolean acceptableBase(@Nullable String base, boolean allowLoopback) {
        if (base == null || base.isEmpty()) return false;
        URI u;
        try {
            u = URI.create(base);
        } catch (IllegalArgumentException e) {
            return false;
        }
        String host = u.getHost();
        if (host == null || u.getRawUserInfo() != null || u.getRawQuery() != null || u.getRawFragment() != null) return false;
        String path = u.getRawPath() == null ? "" : u.getRawPath();
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
        host = host.toLowerCase(Locale.ROOT);
        if (allowLoopback && (host.equals("127.0.0.1") || host.equals("localhost")) && (scheme.equals("http") || scheme.equals("https"))) {
            return true;
        }
        if (!scheme.equals("https")) return false;
        for (Allowed a : ALLOWED) {
            if (a.host().equals(host) && a.port() == u.getPort() && a.path().equals(path)) return true;
        }
        return false;
    }

    /** A stream URL this jar reads ({@code GET}) on {@code route}: {@code url} itself for Cloudflare, a null route or an unknown URL. */
    public static String rewriteRead(String url, @Nullable Route route) {
        if (route == null || url == null) return url;
        URI u = parse(url);
        if (u == null || !"https".equalsIgnoreCase(u.getScheme()) || u.getPort() != -1) return url;
        String host = u.getHost().toLowerCase(Locale.ROOT);
        String path = u.getRawPath() == null ? "" : u.getRawPath();
        if (!path.startsWith("/main/")) return url;
        String prefix = host.equals(PLAY_HOST) ? "/p" : host.equals(LIVE_HOST) ? "/l" : null;
        if (prefix == null) return url;
        return route.base() + prefix + path + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery());
    }

    /** A signed upload URL ({@code PUT}) on {@code route}: path and query untouched, so the signature still holds. */
    public static String rewriteUpload(String url, @Nullable Route route) {
        if (route == null || url == null) return url;
        URI u = parse(url);
        if (u == null || !"https".equalsIgnoreCase(u.getScheme()) || u.getPort() != -1) return url;
        String host = u.getHost().toLowerCase(Locale.ROOT);
        String path = u.getRawPath() == null ? "" : u.getRawPath();
        String query = u.getRawQuery() == null ? "" : "?" + u.getRawQuery();
        if (host.endsWith(R2_SUFFIX) && host.length() > R2_SUFFIX.length() && path.startsWith("/")) {
            return route.base() + "/r2" + path + query;
        }
        if (host.equals(PLAY_HOST) && path.startsWith("/up/")) return route.base() + "/pl" + path + query;
        return url;
    }

    /** The id of the route {@code url} goes through, from {@code routes}; {@link #CLOUDFLARE} for anything else. */
    public static String routeOf(@Nullable String url, List<Route> routes) {
        if (url != null) {
            for (Route r : routes) {
                if (url.startsWith(r.base() + "/")) return r.id();
            }
        }
        return CLOUDFLARE;
    }

    @Nullable
    private static URI parse(String url) {
        try {
            URI u = URI.create(url);
            return u.getHost() == null || u.getRawUserInfo() != null ? null : u;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
