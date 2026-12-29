package games.brennan.dungeontrain.client.live;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.analytics.UiAnalytics;
import games.brennan.dungeontrain.net.relay.LiveFeedClient;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.SignedPut;
import games.brennan.dungeontrain.net.relay.LiveRoutes;
import games.brennan.dungeontrain.net.relay.LiveRoutes.Route;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Which way the Live Feed reaches its stream: Cloudflare (the URLs as the relay gives them), or one of the relay's
 * fallback routes ({@link LiveRoutes}) for a network that cannot reach Cloudflare at all (home connections in China).
 *
 * <p>Two lanes, chosen apart: {@link #read} for watching (TVs, the title-screen feed) and {@link #upload} for
 * streaming. Each is sticky: it stays on its route until {@value #FAILURES_TO_MOVE} transport failures in a row
 * (a connect error or a timeout: any HTTP answer proves the route is reachable) move it to the next one, wrapping
 * round after the last. The route that worked is saved to {@code <gameDir>/dungeontrain/live-route.json} so the next
 * launch starts there, and while a lane is off Cloudflare it checks Cloudflare again every {@link #RECHECK} and goes
 * back once it answers. Nothing changes for anyone who reaches Cloudflare: the lane never leaves it.</p>
 *
 * <p>A stream whose upload works but stays slow may also test the first fallback ({@link #startSpeedTest}, decided
 * by {@link LiveRouteTrial}). That move is for one stream: it is never saved, the Cloudflare check leaves it alone,
 * and the next stream starts on the route it left.</p>
 *
 * <p>Telemetry ({@code live_route} UI events, under the usual network consent): {@code open} when a lane takes a
 * route, {@code confirm_yes} the first time a route serves a lane in a launch. Not {@link UiAnalytics#setVariant}:
 * that slot belongs to the donation experiment.</p>
 *
 * <p>Dev builds only: {@code -Ddungeontrain.liveBlockCloudflare=true} leaves Cloudflare out of both lanes, and
 * {@code =hetzner} leaves out the Hetzner route too, so each fallback can be tested. Release jars ignore it.</p>
 *
 * <p>Process-wide static state like {@code PhotoCdn}'s breaker; {@link #reset} is for tests.</p>
 */
public final class LiveRoutePicker {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final int FAILURES_TO_MOVE = 3;
    static final Duration RECHECK = Duration.ofMinutes(30);
    static final Duration PROBE_TIMEOUT = Duration.ofSeconds(5);
    /** One GET through Cloudflare: answering at all is enough. */
    static final String PROBE_URL = "https://play.dungeon.training/health";
    static final String FILE = "live-route.json";
    static final String BLOCK_PROPERTY = "dungeontrain.liveBlockCloudflare";
    static final String SURFACE = "live_route";
    /** Never tested for speed: it has a monthly data cap and shares the relay's own box. */
    static final String CAPPED_ROUTE = "lightsail";
    /** Route ids the relay's telemetry whitelist knows (dp-relay ui-events.js). */
    private static final Set<String> KNOWN_IDS = Set.of(LiveRoutes.CLOUDFLARE, "hetzner", "lightsail");

    public enum Lane {
        VIEW("view"), UPLOAD("upload");
        final String key;
        Lane(String key) { this.key = key; }
    }

    /** One lane's state; guarded by the class lock. */
    private static final class State {
        String current = LiveRoutes.CLOUDFLARE;
        int failures;
        long lastCheckMs;
        boolean probing;
        final Set<String> confirmed = new HashSet<>();
        boolean announced;
        /** The route left for a faster one ({@link #startSpeedTest}); null when the lane is where failures put it. */
        @Nullable String speedFrom;
        boolean speedTesting;
    }

    private static final State VIEW = new State();
    private static final State UPLOAD = new State();
    private static Supplier<Path> fileSupplier = LiveRoutePicker::defaultFile;
    private static boolean loaded;
    private static String savedView;
    private static String savedUpload;
    @Nullable private static String blockOverride;
    private static boolean telemetry = true;
    private static final HttpClient PROBE = HttpClient.newBuilder().connectTimeout(PROBE_TIMEOUT).build();

    private LiveRoutePicker() {}

    /** The URL to read {@code url} from now (a playlist, a segment, the replay clip). */
    public static String read(String url) {
        Route r = routeFor(Lane.VIEW);
        return LiveRoutes.rewriteRead(url, r);
    }

    /** The signed PUT to send instead of {@code target} now: same headers, URL on the lane's route. */
    public static SignedPut upload(SignedPut target) {
        Route r = routeFor(Lane.UPLOAD);
        String url = LiveRoutes.rewriteUpload(target.url(), r);
        return url.equals(target.url()) ? target : new SignedPut(url, target.headers(), target.expiresAt());
    }

    /** A read of {@code url} reached its server ({@code ok}) or failed in transport. */
    public static void reportRead(String url, boolean ok) {
        report(Lane.VIEW, url, ok, System.currentTimeMillis());
    }

    /** An upload to {@code url} reached its server ({@code ok}) or failed in transport. */
    public static void reportUpload(String url, boolean ok) {
        report(Lane.UPLOAD, url, ok, System.currentTimeMillis());
    }

    /**
     * Whether an upload result says the route itself failed: a transport failure (no answer, a timeout), or, through
     * a fallback, a gateway error (the proxy could not reach the far end). Any other answer proves the route works.
     */
    public static boolean routeFailed(LiveFeedClient.Result r, boolean viaFallback) {
        if (r.status() == 0) {
            Throwable t = r.error();
            while (t != null && t.getCause() != null && !(t instanceof IOException) && !(t instanceof TimeoutException)) t = t.getCause();
            // Our own file already deleted (the encoder keeps a minute of them): nothing was sent, so nothing failed.
            if (t instanceof FileNotFoundException || t instanceof NoSuchFileException) return false;
            return t instanceof IOException || t instanceof TimeoutException;
        }
        return viaFallback && gatewayError(r.status());
    }

    /**
     * A fallback's 502/504 (it could not reach the far end) or 503 (it is switched off: the Lightsail route's
     * monthly data cap answers 503 until the month turns).
     */
    public static boolean gatewayError(int status) {
        return status == 502 || status == 503 || status == 504;
    }

    /** The route id a lane is on now. */
    public static synchronized String currentId(Lane lane) {
        State s = state(lane);
        settle(lane, s);
        return s.current;
    }

    /** Whether {@link #startSpeedTest} has a route to try: uploads are on Cloudflare and an uncapped fallback is offered. */
    public static synchronized boolean canSpeedTest() {
        settle(Lane.UPLOAD, UPLOAD);
        return UPLOAD.speedFrom == null && speedTestRoute() != null;
    }

    /** Send uploads by the first fallback route from now, to measure it. False when there is none to try. */
    public static synchronized boolean startSpeedTest() {
        if (!canSpeedTest()) return false;
        String next = speedTestRoute();
        UPLOAD.speedFrom = UPLOAD.current;
        UPLOAD.speedTesting = true;
        UPLOAD.current = next;
        UPLOAD.failures = 0;
        event(Lane.UPLOAD, next, false);
        return true;
    }

    /** Whether uploads are still on the route under test: one failure there ends the test. */
    public static synchronized boolean speedTesting() {
        return UPLOAD.speedTesting;
    }

    /** The test is over: stay on its route for this stream ({@code keep}), or go back. */
    public static synchronized void endSpeedTest(boolean keep) {
        UPLOAD.speedTesting = false;
        if (!keep) leaveSpeedRoute(UPLOAD);
    }

    /** A new stream begins: uploads start on the route failures chose, not the last stream's faster one. */
    public static synchronized void newStream() {
        UPLOAD.speedTesting = false;
        leaveSpeedRoute(UPLOAD);
    }

    /** Whether {@code url} goes through a fallback route rather than Cloudflare. */
    public static boolean viaFallback(String url) {
        List<Route> routes = LiveRoutes.advertised();
        return routes != null && !LiveRoutes.CLOUDFLARE.equals(LiveRoutes.routeOf(url, routes));
    }

    // ---- internals ----

    /** The route a speed test would use now, or null. */
    @Nullable
    private static String speedTestRoute() {
        List<String> choices = choices();
        if (!LiveRoutes.CLOUDFLARE.equals(UPLOAD.current) || choices.size() < 2) return null;
        String first = choices.get(1);
        return CAPPED_ROUTE.equals(first) ? null : first;
    }

    private static void leaveSpeedRoute(State s) {
        if (s.speedFrom == null) return;
        s.current = s.speedFrom;
        s.speedFrom = null;
        s.speedTesting = false;
        s.failures = 0;
    }

    @Nullable
    private static Route routeFor(Lane lane) {
        String id;
        boolean probe;
        synchronized (LiveRoutePicker.class) {
            State s = state(lane);
            settle(lane, s);
            id = s.current;
            long now = System.currentTimeMillis();
            probe = !LiveRoutes.CLOUDFLARE.equals(id) && s.speedFrom == null && !s.probing && now - s.lastCheckMs >= RECHECK.toMillis()
                && !blocked().contains(LiveRoutes.CLOUDFLARE);
            if (probe) {
                s.probing = true;
                s.lastCheckMs = now;
            }
        }
        if (probe) probeCloudflare(lane);
        return find(id);
    }

    /** The lane's choices now: Cloudflare, then the advertised routes, minus what the dev switch blocks. */
    static List<String> choices() {
        List<String> ids = new ArrayList<>();
        ids.add(LiveRoutes.CLOUDFLARE);
        List<Route> routes = LiveRoutes.advertised();
        if (routes != null) routes.forEach(r -> ids.add(r.id()));
        Set<String> blocked = blocked();
        List<String> open = ids.stream().filter(id -> !blocked.contains(id)).toList();
        // Never block everything: with no fallback advertised, Cloudflare is all there is.
        return open.isEmpty() ? List.of(LiveRoutes.CLOUDFLARE) : open;
    }

    @Nullable
    private static Route find(String id) {
        List<Route> routes = LiveRoutes.advertised();
        if (routes == null || LiveRoutes.CLOUDFLARE.equals(id)) return null;
        for (Route r : routes) if (r.id().equals(id)) return r;
        return null;
    }

    /** Keep the lane on a route that is still offered: the saved one on first use, else the first choice. */
    private static void settle(Lane lane, State s) {
        load();
        List<String> choices = choices();
        if (!s.announced) {
            String saved = lane == Lane.VIEW ? savedView : savedUpload;
            if (saved != null && choices.contains(saved) && LiveRoutes.advertised() != null) s.current = saved;
        }
        if (!choices.contains(s.current)) {
            s.current = choices.get(0);
            s.speedFrom = null;
            s.speedTesting = false;
            s.failures = 0;
        }
        if (!s.announced && LiveRoutes.advertised() != null) {
            s.announced = true;
            if (!LiveRoutes.CLOUDFLARE.equals(s.current)) {
                LOGGER.info("[DungeonTrain] live route: {} starts on {}", lane.key, s.current);
                event(lane, s.current, false);
            }
        }
    }

    static void report(Lane lane, String url, boolean ok, long nowMs) {
        List<Route> routes = LiveRoutes.advertised();
        String id = LiveRoutes.routeOf(url, routes == null ? List.of() : routes);
        boolean persist = false;
        synchronized (LiveRoutePicker.class) {
            State s = state(lane);
            settle(lane, s);
            if (!id.equals(s.current)) return; // an older session still on the route we left
            if (ok) {
                s.failures = 0;
                if (s.confirmed.add(id)) {
                    event(lane, id, true);
                    persist = true;
                }
            } else if (s.speedTesting) {
                leaveSpeedRoute(s);
            } else if (++s.failures >= FAILURES_TO_MOVE) {
                List<String> choices = choices();
                int at = choices.indexOf(s.current);
                String next = choices.get((at + 1) % choices.size());
                s.failures = 0;
                if (!next.equals(s.current)) {
                    LOGGER.info("[DungeonTrain] live route: {} unreachable via {} ({} failures in a row), trying {}",
                        lane.key, s.current, FAILURES_TO_MOVE, next);
                    s.current = next;
                    s.speedFrom = null;
                    s.lastCheckMs = nowMs;
                    event(lane, next, false);
                }
            }
        }
        if (persist) save();
    }

    /** Off Cloudflare: one GET through it in the background; any answer moves the lane back. */
    private static void probeCloudflare(Lane lane) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(PROBE_URL)).timeout(PROBE_TIMEOUT).GET().build();
        PROBE.sendAsync(req, HttpResponse.BodyHandlers.discarding()).whenComplete((resp, error) -> {
            synchronized (LiveRoutePicker.class) {
                State s = state(lane);
                s.probing = false;
                if (error != null || resp == null || LiveRoutes.CLOUDFLARE.equals(s.current)) return;
                LOGGER.info("[DungeonTrain] live route: Cloudflare answers again; {} goes back to it", lane.key);
                s.current = LiveRoutes.CLOUDFLARE;
                s.failures = 0;
                event(lane, s.current, false);
            }
        });
    }

    private static State state(Lane lane) {
        return lane == Lane.VIEW ? VIEW : UPLOAD;
    }

    /** Route ids the dev switch leaves out; always empty on a release jar. */
    static Set<String> blocked() {
        String v = blockOverride != null ? blockOverride
            : DungeonTrain.isDevBuild() ? System.getProperty(BLOCK_PROPERTY, "") : "";
        v = v.trim().toLowerCase(Locale.ROOT);
        if (v.equals("true") || v.equals(LiveRoutes.CLOUDFLARE)) return Set.of(LiveRoutes.CLOUDFLARE);
        if (v.equals("hetzner")) return Set.of(LiveRoutes.CLOUDFLARE, "hetzner");
        return Set.of();
    }

    private static void event(Lane lane, String id, boolean served) {
        if (!telemetry || !KNOWN_IDS.contains(id)) return;
        String target = lane.key + "_" + id;
        if (served) UiAnalytics.confirm(SURFACE, target, true);
        else UiAnalytics.shown(SURFACE, target);
    }

    // ---- persistence: the route that last served each lane ----

    private static Path defaultFile() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("dungeontrain").resolve(FILE);
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            Path f = fileSupplier.get();
            if (!Files.isRegularFile(f)) return;
            JsonObject o = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
            savedView = idIn(o, Lane.VIEW.key);
            savedUpload = idIn(o, Lane.UPLOAD.key);
        } catch (Exception e) {
            LOGGER.debug("[DungeonTrain] live route: could not read {}: {}", FILE, e.toString());
        }
    }

    @Nullable
    private static String idIn(JsonObject o, String key) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive()) return null;
        String id = o.get(key).getAsString();
        return id.matches("[a-z][a-z0-9-]{0,15}") ? id : null;
    }

    private static void save() {
        JsonObject o = new JsonObject();
        synchronized (LiveRoutePicker.class) {
            // A lane that has not served this launch keeps what it saved last time: a viewing-only
            // launch must not reset the upload route to Cloudflare, and the other way round.
            savedView = VIEW.confirmed.isEmpty() ? savedView : VIEW.current;
            savedUpload = UPLOAD.confirmed.isEmpty() ? savedUpload
                : UPLOAD.speedFrom != null ? UPLOAD.speedFrom : UPLOAD.current;
            if (savedView != null) o.addProperty(Lane.VIEW.key, savedView);
            if (savedUpload != null) o.addProperty(Lane.UPLOAD.key, savedUpload);
        }
        try {
            Path f = fileSupplier.get();
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(FILE + ".tmp");
            Files.writeString(tmp, o.toString(), StandardCharsets.UTF_8);
            Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            LOGGER.debug("[DungeonTrain] live route: could not save {}: {}", FILE, e.toString());
        }
    }

    /** Tests only: forget everything, save to {@code file}, block {@code block} (as the dev switch would), no telemetry. */
    static synchronized void reset(Path file, @Nullable String block) {
        for (State s : List.of(VIEW, UPLOAD)) {
            s.current = LiveRoutes.CLOUDFLARE;
            s.failures = 0;
            s.lastCheckMs = Long.MAX_VALUE / 2; // no background probe in tests
            s.probing = false;
            s.confirmed.clear();
            s.announced = false;
            s.speedFrom = null;
            s.speedTesting = false;
        }
        fileSupplier = () -> file;
        loaded = false;
        savedView = null;
        savedUpload = null;
        blockOverride = block;
        telemetry = false;
    }
}
