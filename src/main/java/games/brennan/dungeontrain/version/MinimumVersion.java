package games.brennan.dungeontrain.version;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.VersionInfo;
import games.brennan.dungeontrain.client.version.compare.FullSemver;
import games.brennan.dungeontrain.client.version.compare.InstalledVersion;
import games.brennan.dungeontrain.client.version.compare.Platform;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The oldest Dungeon Train build still allowed to play on record, per launcher, as the relay serves it
 * at {@code GET /versions/minimum}. A build below it plays only in Free Play
 * ({@link games.brennan.dungeontrain.cheat.OutdatedBuildIntegrity}) and the title screen shows a card that
 * can only send the player to update ({@code client/version/UpdatePromptHandler}).
 *
 * <p>The floor is per launcher because CurseForge holds a new file for review: its floor moves only once
 * CurseForge lists the build, while Modrinth's (which every other launcher follows) moves as soon as
 * Modrinth has it. The relay decides both; this only reads them.</p>
 *
 * <p>The answer is saved, so a build that cannot reach the relay keeps applying the last floor it saw. A
 * fresh install that has never had an answer has no floor. The relay's own backstop still files its runs
 * Free Play once it is online. Every fault (no answer, a malformed one, an unreadable cache) means "keep
 * what is known", never "invent a floor".</p>
 *
 * <p>Sends no player data, so it needs no internet consent, like the update feed. Safe on a dedicated
 * server: nothing here touches client classes.</p>
 */
public final class MinimumVersion {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String ENDPOINT = "/versions/minimum";
    static final String CACHE_FILE = "minimum-version.json";
    /** Dev-build seam: read the floors from this URL instead of the relay. */
    static final String URL_PROPERTY = "dungeontrain.minimumVersionUrl";
    /** Floors move at most a few times a month; asking every half hour is plenty. */
    private static final long REFRESH_INTERVAL_MS = 30L * 60L * 1000L;
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private static final HttpClient CLIENT = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(TIMEOUT)
        .build();

    private static final AtomicLong LAST_ATTEMPT_MS = new AtomicLong(0L);
    @Nullable private static volatile Floors floors;

    private MinimumVersion() {}

    /** One floor per launcher; {@code null} means no floor there. */
    public record Floors(@Nullable FullSemver modrinth, @Nullable FullSemver curseforge) {

        public static final Floors NONE = new Floors(null, null);

        @Nullable
        public FullSemver forPlatform(Platform platform) {
            return platform == Platform.CURSEFORGE ? curseforge : modrinth;
        }

        /** The lower floor, for a build whose launcher is not known (a dedicated server). */
        @Nullable
        public FullSemver lowest() {
            if (modrinth == null) return curseforge;
            if (curseforge == null) return modrinth;
            return modrinth.compareTo(curseforge) <= 0 ? modrinth : curseforge;
        }
    }

    /** The floors as last known: the relay's latest answer, else the saved one, else none. */
    public static Floors current() {
        Floors known = floors;
        if (known != null) return known;
        Floors loaded = readCache(cachePath());
        floors = loaded;
        return loaded;
    }

    /**
     * Is this build below the floor for {@code platform}? Always false for a dev build, unless
     * {@code -PmockInstalledVersion} pretends to be an older one (the Gate 2 seam).
     */
    public static boolean isBelow(Platform platform) {
        return !exempt() && isBelow(InstalledVersion.get(), current().forPlatform(platform));
    }

    /** {@link #isBelow(Platform)} against the lower floor, for a server that cannot know its players' launchers. */
    public static boolean isBelowLowest() {
        return !exempt() && isBelow(InstalledVersion.get(), current().lowest());
    }

    static boolean exempt() {
        return DungeonTrain.isDevBuild() && !InstalledVersion.isMocked();
    }

    /**
     * Pure: is {@code installed} older than {@code floor}? Compared on major.minor, so the auto-release
     * cascade's patch ticks of the floor's release all count as at or above it. An unreadable version or
     * no floor is never below.
     */
    static boolean isBelow(Optional<FullSemver> installed, @Nullable FullSemver floor) {
        if (floor == null || installed.isEmpty()) return false;
        FullSemver v = installed.get();
        if (v.major() != floor.major()) return v.major() < floor.major();
        return v.minor() < floor.minor();
    }

    /** Ask the relay again unless it was asked recently. Returns at once; the answer lands later. */
    public static void refreshIfStale() {
        long now = System.currentTimeMillis();
        long last = LAST_ATTEMPT_MS.get();
        if (last != 0L && now - last < REFRESH_INTERVAL_MS) return;
        if (!LAST_ATTEMPT_MS.compareAndSet(last, now)) return;
        current(); // load the saved floors before the answer can race them
        fetch();
    }

    private static void fetch() {
        HttpRequest req;
        try {
            req = HttpRequest.newBuilder(URI.create(url()))
                .header("User-Agent", "DungeonTrain-Mod/" + VersionInfo.VERSION)
                .timeout(TIMEOUT)
                .GET()
                .build();
        } catch (IllegalArgumentException e) {
            LOGGER.warn("[DungeonTrain] Minimum version: bad URL");
            return;
        }
        CLIENT.sendAsync(req, HttpResponse.BodyHandlers.ofString())
            .thenAccept(resp -> accept(resp.statusCode(), resp.body()))
            .exceptionally(t -> {
                LOGGER.debug("[DungeonTrain] Minimum version: request failed: {}", t.toString());
                return null;
            });
    }

    private static String url() {
        String override = System.getProperty(URL_PROPERTY);
        if (DungeonTrain.isDevBuild() && override != null && !override.isBlank()) return override.strip();
        return DungeonTrain.relayBaseUrl() + ENDPOINT;
    }

    /** A 200 replaces the floors (the relay is the authority, so an unmarked floor can fall). Anything else keeps them. */
    static void accept(int status, @Nullable String body) {
        if (status != 200) {
            LOGGER.debug("[DungeonTrain] Minimum version: HTTP {}, keeping the known floors", status);
            return;
        }
        Optional<Floors> parsed = parse(body);
        if (parsed.isEmpty()) {
            LOGGER.warn("[DungeonTrain] Minimum version: unreadable answer, keeping the known floors");
            return;
        }
        Floors next = parsed.get();
        floors = next;
        writeCache(cachePath(), next);
        LOGGER.info("[DungeonTrain] Minimum version: modrinth={} curseforge={}", next.modrinth(), next.curseforge());
    }

    /** Pure: {@code {"modrinth":"x.y.z"|null,"curseforge":"x.y.z"|null}}. Empty only when the body is not an object. */
    static Optional<Floors> parse(@Nullable String body) {
        if (body == null || body.isBlank()) return Optional.empty();
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) return Optional.empty();
            JsonObject o = root.getAsJsonObject();
            return Optional.of(new Floors(version(o, "modrinth"), version(o, "curseforge")));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    @Nullable
    private static FullSemver version(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || !e.isJsonPrimitive()) return null;
        return FullSemver.parse(e.getAsString()).orElse(null);
    }

    static String serialise(Floors f) {
        JsonObject o = new JsonObject();
        if (f.modrinth() != null) o.addProperty("modrinth", f.modrinth().toString());
        if (f.curseforge() != null) o.addProperty("curseforge", f.curseforge().toString());
        return o.toString();
    }

    private static Path cachePath() {
        return PlayerDataPaths.root().resolve(CACHE_FILE);
    }

    static Floors readCache(Path path) {
        try {
            if (!Files.isRegularFile(path)) return Floors.NONE;
            return parse(Files.readString(path, StandardCharsets.UTF_8)).orElse(Floors.NONE);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Minimum version: could not read the saved floors: {}", e.toString());
            return Floors.NONE;
        }
    }

    static void writeCache(Path path, Floors f) {
        try {
            Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(CACHE_FILE + ".tmp");
            Files.writeString(tmp, serialise(f), StandardCharsets.UTF_8);
            Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Minimum version: could not save the floors: {}", e.toString());
        }
    }

    /** Test seam: forget what is known. */
    static void resetForTest(@Nullable Floors to) {
        floors = to;
        LAST_ATTEMPT_MS.set(0L);
    }
}
