package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.live.LiveChatRules;
import games.brennan.dungeontrain.client.live.LiveClaimInfo;
import games.brennan.dungeontrain.client.live.life.LiveLifeStats;
import games.brennan.dungeontrain.discord.chat.ChatReaction;
import games.brennan.dungeontrain.discord.chat.ChatReactionCodec;
import games.brennan.dungeontrain.discord.chat.ChatReactionEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/**
 * The Live Feed's relay calls, and the direct-to-R2 upload the relay signs for.
 *
 * <p>Relay routes (all under the cap base URL): {@code POST /live/claim} takes the channel,
 * {@code POST /live/presign} returns signed PUT URLs for named files (and is the heartbeat),
 * {@code POST /live/stop} ends a stream, {@code GET /live/status} is what viewers poll. The R2
 * PUT goes straight to the storage endpoint with exactly the headers the relay signed — a changed
 * {@code Cache-Control} is a 403 from R2, by design.</p>
 *
 * <p>Every method returns a {@link Result}; nothing here throws across the async boundary.</p>
 */
public final class LiveFeedClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The relay calls' shared client: refreshed when idle, dead sockets retried (see {@link RelayConnection}). */
    private static final RelayConnection RELAY = new RelayConnection("Live", LiveFeedClient::newRelayClient);

    /**
     * The POST routes safe to send again when a first send may or may not have reached the relay: each
     * answers a repeat as it did the first (dp-relay: presign re-signs, stop/died/mark set their time once,
     * died keeps the open takeover window, join/closecall/chat-died repeat quietly, takeover routes hand
     * back the same ticket or poll, gift/viewers reads, gift/withdraw finds nothing left). Every other POST
     * is sent once, on a fresh connection: chat lines and moments would post twice, a claim would start a
     * second session, and gift/report routes answer a repeat with 409/404 that callers read as failure.
     */
    static final java.util.Set<String> RESENDABLE_POSTS = java.util.Set.of(
        "/live/presign", "/live/stop", "/live/died/mark", "/live/died",
        "/live/chat/join", "/live/closecall", "/live/chat/died",
        "/live/gift/viewers", "/live/gift/withdraw",
        "/live/takeover/accept", "/live/takeover/request", "/live/takeover/cancel");

    private static HttpClient newRelayClient() {
        return HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1) // the relay is bare Node; avoid h2c
            .connectTimeout(Duration.ofSeconds(8))
            .build();
    }
    private static final HttpClient STORAGE = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build();
    private static final Duration RELAY_TIMEOUT = Duration.ofSeconds(10);
    /** Longer than LiveUploader ever waits, so it gives a slow piece up before this starts it over. */
    private static final Duration UPLOAD_TIMEOUT = Duration.ofSeconds(35);
    /** Immediate re-tries of an upload whose connection failed (see {@link #withTransportRetry}). */
    private static final int UPLOAD_RETRIES = 2;

    private LiveFeedClient() {}

    /** Status + parsed JSON body (null when the body was not an object). 0 = transport failure. */
    public record Result(int status, @Nullable JsonObject body, @Nullable Throwable error) {
        public boolean ok() { return status >= 200 && status < 300 && body != null; }
        public boolean forbidden() { return status == 403; }
        public String str(String key) {
            return body != null && body.has(key) && !body.get(key).isJsonNull() ? body.get(key).getAsString() : "";
        }
    }

    /** One signed upload: URL plus the exact headers to send with it. */
    public record SignedPut(String url, Map<String, String> headers, long expiresAt) {}

    /**
     * The streamer's own linked Twitch channel, as the relay knows it at claim time (twitch-links.js):
     * the handle, and whether they opted in to the restream onto it and to having its title set.
     */
    public record Twitch(String login, String url, boolean restream, boolean setTitle) {}

    /**
     * Which of the relay's re-sends of the stream are paused right now ({@code outputs} on a claim reply,
     * relay stream-outputs.js): DT's Twitch, YouTube and Kick, and the restream onto a streamer's own
     * channel. Only an explicit {@code "paused"} pauses one; a relay that says nothing (older) pauses
     * nothing, so links show as they always have.
     */
    public record Outputs(boolean twitchPaused, boolean youtubePaused, boolean kickPaused, boolean restreamPaused) {
        public static final Outputs NONE_PAUSED = new Outputs(false, false, false, false);
    }

    /** The {@code outputs} object of a claim reply, or {@link Outputs#NONE_PAUSED} when absent or malformed. */
    static Outputs parseOutputs(@Nullable JsonObject body) {
        if (body == null || !body.has("outputs") || !body.get("outputs").isJsonObject()) return Outputs.NONE_PAUSED;
        JsonObject o = body.getAsJsonObject("outputs");
        return new Outputs(paused(o, "twitch"), paused(o, "youtube"), paused(o, "kick"), paused(o, "restream"));
    }

    /**
     * Whether a presign reply says this stream is on TikTok right now ({@code outputs.tiktok == "live"}, relay
     * tiktok-live.js). TikTok is not fed by the relay: the relay says "live" only while TikTok itself reports the
     * broadcast and the page that feeds it reports this very stream. Anything else, an older relay included, is
     * false, so a player is never told they are on TikTok on a guess.
     */
    public static boolean parseTikTokLive(Result r) {
        if (!r.ok() || !r.body().has("outputs") || !r.body().get("outputs").isJsonObject()) return false;
        JsonObject o = r.body().getAsJsonObject("outputs");
        return o.has("tiktok") && o.get("tiktok").isJsonPrimitive() && o.getAsJsonPrimitive("tiktok").isString()
            && "live".equals(o.get("tiktok").getAsString());
    }

    /**
     * Whether a presign reply says Kick does not get this stream right now ({@code outputs.kick}): our push there is
     * off, or this streamer keeps Kick off. Null when the reply does not say (failed, or an older relay).
     */
    @Nullable
    public static Boolean parseKickPaused(Result r) {
        if (!r.ok() || !r.body().has("outputs") || !r.body().get("outputs").isJsonObject()) return null;
        JsonObject o = r.body().getAsJsonObject("outputs");
        return o.has("kick") ? paused(o, "kick") : null;
    }

    private static boolean paused(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.getAsJsonPrimitive(key).isString()
            && "paused".equals(o.get(key).getAsString());
    }

    /**
     * What a claim gives the streamer. {@code twitch} is null when they have not linked a channel.
     * {@code segmentSeconds}/{@code listSize}/{@code keyframeSeconds}: the stream's HLS cadence when the
     * relay sets one (3 s segments, a 20-entry window and 3 s keyframes while the server's Quicker Streams
     * reward is on, by default; the relay's env decides), 0 when it does not (the client config and the
     * encoder's defaults then decide). Fixed for the session: a change lands on the next claim.
     * {@code video}: the picture the relay raises this stream to (1080p while the server's HD Streams reward
     * is on), or null when it does not (the player's own Video size and bitrate decide).
     */
    public record Claim(String session, String token, String playlistUrl, @Nullable String prevName, @Nullable Twitch twitch,
                        int segmentSeconds, int listSize, int keyframeSeconds, String channel, Outputs outputs,
                        @Nullable Video video) {
        public Claim(String session, String token, String playlistUrl, @Nullable String prevName, @Nullable Twitch twitch,
                     int segmentSeconds, int listSize, int keyframeSeconds, String channel, Outputs outputs) {
            this(session, token, playlistUrl, prevName, twitch, segmentSeconds, listSize, keyframeSeconds, channel, outputs, null);
        }

        public Claim(String session, String token, String playlistUrl, @Nullable String prevName) {
            this(session, token, playlistUrl, prevName, null, 0, 0, 0, CHANNEL_MAIN);
        }

        public Claim(String session, String token, String playlistUrl, @Nullable String prevName, @Nullable Twitch twitch,
                     int segmentSeconds, int listSize, int keyframeSeconds, String channel) {
            this(session, token, playlistUrl, prevName, twitch, segmentSeconds, listSize, keyframeSeconds, channel, Outputs.NONE_PAUSED);
        }

        public Claim(String session, String token, String playlistUrl, @Nullable String prevName, @Nullable Twitch twitch,
                     int segmentSeconds, int listSize, int keyframeSeconds) {
            this(session, token, playlistUrl, prevName, twitch, segmentSeconds, listSize, keyframeSeconds, CHANNEL_MAIN);
        }

        public Claim {
            channel = CHANNEL_SECOND.equals(channel) ? CHANNEL_SECOND : CHANNEL_MAIN;
            outputs = outputs == null ? Outputs.NONE_PAUSED : outputs;
        }

        /** This stream went out on the second channel (the Two Streams reward), alongside another streamer. */
        public boolean second() {
            return CHANNEL_SECOND.equals(channel);
        }
    }

    /** The relay's channel names: the first (main) stream, and the second one the Two Streams reward opens. */
    public static final String CHANNEL_MAIN = "main", CHANNEL_SECOND = "second";

    /** The segment lengths a claim may set; anything outside reads as unset. Matches the config's own range. */
    static final int MIN_SEGMENT_SECONDS = 2, MAX_SEGMENT_SECONDS = 30;
    /** A claim's {@code video} bounds: 720p to 1080p wide, a 720p bitrate up to the config's own ceiling. */
    static final int MIN_VIDEO_WIDTH = 1280, MAX_VIDEO_WIDTH = 1920, MIN_VIDEO_KBPS = 2500, MAX_VIDEO_KBPS = 8000;

    /** HD Streams: the broadcast width (even, 16:9 box) and video bitrate ceiling the relay raises a stream to. */
    public record Video(int width, int kbps) { }
    /** Playlist window sizes a claim may set; anything outside reads as unset. */
    static final int MIN_LIST_SIZE = 3, MAX_LIST_SIZE = 60;
    /** Keyframe intervals a claim may set (Twitch caps them at 4 s); the encoder still checks it divides the segment. */
    static final int MIN_KEYFRAME_SECONDS = 1, MAX_KEYFRAME_SECONDS = 4;

    /** Where a chat line was typed: the relay's {@code source} field. */
    public enum Source {
        GAME, DISCORD, TWITCH, KICK, YOUTUBE, TIKTOK, FACEBOOK, INSTAGRAM, WEB, OTHER;

        /** {@code "game"} → GAME, {@code "discord"} → DISCORD, {@code "twitch"} → TWITCH, {@code "kick"} → KICK, {@code "youtube"}, {@code "tiktok"}, {@code "facebook"}, {@code "instagram"} → theirs, {@code "web"} → WEB; anything else OTHER. */
        public static Source parse(@Nullable String s) {
            if (s == null) return OTHER;
            return switch (s) {
                case "game" -> GAME;
                case "discord" -> DISCORD;
                case "twitch" -> TWITCH;
                case "kick" -> KICK;
                case "youtube" -> YOUTUBE;
                case "tiktok" -> TIKTOK;
                case "facebook" -> FACEBOOK;
                case "instagram" -> INSTAGRAM;
                case "web" -> WEB;
                default -> OTHER;
            };
        }

        /** The relay's source name when it is a well-formed id ({@code [a-z0-9_]{1,24}}), else null. Pure. */
        @Nullable
        public static String id(@Nullable String s) {
            return s != null && SOURCE_ID.matcher(s).matches() ? s : null;
        }

        private static final java.util.regex.Pattern SOURCE_ID = java.util.regex.Pattern.compile("[a-z0-9_]{1,24}");
    }

    /** How a game line's player is in the room: the relay's {@code via} — the Live Eye (the streamer) or a TV. */
    public enum Via {
        EYE, TV;

        /** {@code "eye"} → EYE, {@code "tv"} → TV; anything else (or none, from an older relay) null. */
        @Nullable
        public static Via parse(@Nullable String s) {
            if (s == null) return null;
            return switch (s) {
                case "eye" -> EYE;
                case "tv" -> TV;
                default -> null;
            };
        }
    }

    /**
     * One line of the stream's chat room. {@code uuid} is the Minecraft player who typed it when it
     * came from the game (dashes stripped, lower-case), null for a Discord or Twitch post; {@code source}
     * tells the rooms apart, and {@code via} (game lines only, may be null) how its player is in the room.
     */
    public record ChatLine(long seq, long ts, String author, @Nullable String uuid, String content, Source source,
                           @Nullable LogRequest logRequest, @Nullable Via via, @Nullable LiveTakeoverClient.PollLine poll,
                           @Nullable Moment moment, @Nullable RestartNotice restart, @Nullable Death death,
                           @Nullable Map<String, String> tr, @Nullable LinkedChannel channel, @Nullable String src,
                           @Nullable String sourceId, @Nullable Honour honour, boolean known, @Nullable Left left) {
        /**
         * {@code tr}: the relay's translations of this line already known when it was read (locale → text), else null.
         * {@code channel}: the streamer's Twitch this line links, else null.
         * {@code src}: the language the line was found in (a language tag), for its translation's flag, else null.
         * {@code sourceId}: the relay's own name for the source ({@link Source#id}), kept so a source this build has
         * no constant for still finds its icon and colour in the relay's catalog ({@code LiveChatSources}); else null.
         * {@code honour}: the flower this line says was planted for someone who died, else null.
         * {@code known}: a Twitch or Kick sender who may be named over a plant; false from every other source.
         * {@code left}: who this line says left something on the streamer's train, else null.
         */
        public ChatLine {
            tr = tr == null || tr.isEmpty() ? null : Map.copyOf(tr);
            sourceId = Source.id(sourceId);
        }

        public ChatLine(long seq, long ts, String author, @Nullable String uuid, String content, Source source,
                        @Nullable LogRequest logRequest, @Nullable Via via, @Nullable LiveTakeoverClient.PollLine poll,
                        @Nullable Moment moment, @Nullable RestartNotice restart, @Nullable Death death,
                        @Nullable Map<String, String> tr, @Nullable LinkedChannel channel, @Nullable String src,
                        @Nullable String sourceId) {
            this(seq, ts, author, uuid, content, source, logRequest, via, poll, moment, restart, death, tr, channel, src, sourceId, null, false);
        }

        public ChatLine(long seq, long ts, String author, @Nullable String uuid, String content, Source source,
                        @Nullable LogRequest logRequest, @Nullable Via via, @Nullable LiveTakeoverClient.PollLine poll,
                        @Nullable Moment moment, @Nullable RestartNotice restart, @Nullable Death death,
                        @Nullable Map<String, String> tr, @Nullable LinkedChannel channel, @Nullable String src,
                        @Nullable String sourceId, @Nullable Honour honour, boolean known) {
            this(seq, ts, author, uuid, content, source, logRequest, via, poll, moment, restart, death, tr, channel, src, sourceId, honour, known, null);
        }

        public ChatLine(long seq, long ts, String author, @Nullable String uuid, String content, Source source,
                        @Nullable LogRequest logRequest, @Nullable Via via, @Nullable LiveTakeoverClient.PollLine poll,
                        @Nullable Moment moment, @Nullable RestartNotice restart, @Nullable Death death,
                        @Nullable Map<String, String> tr, @Nullable LinkedChannel channel, @Nullable String src) {
            this(seq, ts, author, uuid, content, source, logRequest, via, poll, moment, restart, death, tr, channel, src, null);
        }

        public ChatLine(long seq, long ts, String author, @Nullable String uuid, String content, Source source,
                        @Nullable LogRequest logRequest, @Nullable Via via, @Nullable LiveTakeoverClient.PollLine poll,
                        @Nullable Moment moment, @Nullable RestartNotice restart, @Nullable Death death,
                        @Nullable Map<String, String> tr, @Nullable LinkedChannel channel) {
            this(seq, ts, author, uuid, content, source, logRequest, via, poll, moment, restart, death, tr, channel, null);
        }

        public ChatLine(long seq, long ts, String author, @Nullable String uuid, String content, Source source,
                        @Nullable LogRequest logRequest, @Nullable Via via, @Nullable LiveTakeoverClient.PollLine poll,
                        @Nullable Moment moment, @Nullable RestartNotice restart, @Nullable Death death,
                        @Nullable Map<String, String> tr) {
            this(seq, ts, author, uuid, content, source, logRequest, via, poll, moment, restart, death, tr, null);
        }

        public ChatLine(long seq, long ts, String author, @Nullable String uuid, String content, Source source,
                        @Nullable LogRequest logRequest, @Nullable Via via, @Nullable LiveTakeoverClient.PollLine poll,
                        @Nullable Moment moment, @Nullable RestartNotice restart, @Nullable Death death) {
            this(seq, ts, author, uuid, content, source, logRequest, via, poll, moment, restart, death, null);
        }

        public ChatLine(long seq, long ts, String author, @Nullable String uuid, String content, Source source,
                        @Nullable LogRequest logRequest, @Nullable Via via, @Nullable LiveTakeoverClient.PollLine poll,
                        @Nullable Moment moment, @Nullable RestartNotice restart) {
            this(seq, ts, author, uuid, content, source, logRequest, via, poll, moment, restart, null);
        }

        public ChatLine(long seq, long ts, String author, @Nullable String uuid, String content, Source source,
                        @Nullable LogRequest logRequest, @Nullable Via via, @Nullable LiveTakeoverClient.PollLine poll,
                        @Nullable Moment moment) {
            this(seq, ts, author, uuid, content, source, logRequest, via, poll, moment, null);
        }

        public ChatLine(long seq, long ts, String author, @Nullable String uuid, String content, Source source,
                        @Nullable LogRequest logRequest, @Nullable Via via, @Nullable LiveTakeoverClient.PollLine poll) {
            this(seq, ts, author, uuid, content, source, logRequest, via, poll, null);
        }

        public ChatLine(long seq, long ts, String author, @Nullable String uuid, String content, Source source) {
            this(seq, ts, author, uuid, content, source, null, null, null);
        }

        public ChatLine(long seq, long ts, String author, @Nullable String uuid, String content, Source source,
                        @Nullable LogRequest logRequest, @Nullable Via via) {
            this(seq, ts, author, uuid, content, source, logRequest, via, null);
        }

        public ChatLine(long seq, long ts, String author, @Nullable String uuid, String content, Source source,
                        @Nullable LogRequest logRequest) {
            this(seq, ts, author, uuid, content, source, logRequest, null);
        }

        /** Typed in some Minecraft world (and so possibly already shown by vanilla chat). */
        public boolean fromGame() {
            return source == Source.GAME;
        }
    }

    /** What a streamer's moment line is about: the relay's {@code moment.kind}. */
    public enum MomentKind {
        ADVANCEMENT("advancement"), PHOTO("photo"), BOOK("book");

        public final String wire;

        MomentKind(String wire) {
            this.wire = wire;
        }

        /** {@code "advancement"} / {@code "photo"} / {@code "book"}; anything else (a newer relay's kind) null. */
        @Nullable
        public static MomentKind parse(@Nullable String s) {
            if (s == null) return null;
            for (MomentKind k : values()) {
                if (k.wire.equals(s)) return k;
            }
            return null;
        }
    }

    /** A streamer's Twitch channel a chat line links: the login in Twitch's own alphabet, lower-cased, and their name. */
    public record LinkedChannel(String login, String name) {}

    /** A line's {@code channel}, or null when absent or its login is not a real one (the URL is built from it). */
    @Nullable
    static LinkedChannel parseChannel(JsonObject m) {
        if (!m.has("channel") || !m.get("channel").isJsonObject()) return null;
        JsonObject o = m.getAsJsonObject("channel");
        String login = str(o, "login");
        if (login == null || !login.matches("[A-Za-z0-9_]{3,25}")) return null;
        return new LinkedChannel(login.toLowerCase(java.util.Locale.ROOT), LiveChatRules.clean(str(o, "name"), LiveChatRules.MAX_AUTHOR));
    }

    /**
     * A streamer's moment the relay attached to a game line ({@code moment}): an advancement earned, a
     * photo taken or a book written. {@code title} is the advancement or book title (empty for a photo),
     * {@code excerpt} a book's first lines (empty otherwise). Both already cleaned.
     */
    public record Moment(MomentKind kind, String title, String excerpt) {}

    /** Longest moment title kept; the relay caps at the same length. */
    public static final int MAX_MOMENT_TITLE = 80;
    /** Longest book excerpt kept; the relay caps at the same length. */
    public static final int MAX_MOMENT_EXCERPT = 240;

    /** The moment on a chat-line object, or null when it carries none (or one this client doesn't know). */
    @Nullable
    /**
     * The relay is restarting, or just has (live-restart.js): {@code resumeBy} the relay's estimate of
     * when chat and stream are back (relay clock, 0 when absent), {@code countdown} 3, 2, 1 (0 when
     * absent), {@code local} the line saying the game carries on and saves locally, {@code resumed} the
     * line saying they are back.
     */
    public record RestartNotice(long resumeBy, int countdown, boolean local, boolean resumed) {}

    /**
     * Someone in the room died: a TV watcher ({@code POST /live/chat/died}), or with {@code streamer} the one on air
     * ({@code POST /live/died/mark}). {@code name} who, {@code message}
     * vanilla's death message as component JSON (null when the relay kept text only), for each reader to
     * render in their own language. The line's {@code content} is the English fallback.
     */
    public record Death(String name, @Nullable String message, boolean streamer) {
        public Death(String name, @Nullable String message) {
            this(name, message, false);
        }
    }

    /** Longest death-message JSON kept; the relay caps at the same size. */
    public static final int MAX_DEATH_MESSAGE = 2048;

    @Nullable
    static Death parseDeath(JsonObject m) {
        if (!m.has("death") || !m.get("death").isJsonObject()) return null;
        JsonObject o = m.getAsJsonObject("death");
        String name = LiveChatRules.clean(str(o, "name"), LiveChatRules.MAX_AUTHOR);
        if (name.isBlank()) return null;
        String message = null;
        if (o.has("message") && o.get("message").isJsonObject()) {
            String json = o.get("message").toString();
            if (json.length() <= MAX_DEATH_MESSAGE) message = json;
        }
        return new Death(name, message, flag(o, "streamer"));
    }

    /**
     * A flower planted for someone who died in the room ({@code POST /live/chat/honour}): {@code name} planted
     * {@code flower} (English; {@code flowerKey} its lang key, null when the relay dropped it) for {@code target}, in
     * the words numbered {@code verb} and {@code phrase}. {@code newcomer}: from a Twitch or Kick chatter who gets no name
     * tag over it. The line's {@code content} is the whole sentence in English.
     */
    public record Honour(String name, String target, String flower, @Nullable String flowerKey, int verb, int phrase,
                         boolean newcomer) {
        public Honour(String name, String target, String flower, @Nullable String flowerKey, int verb, int phrase) {
            this(name, target, flower, flowerKey, verb, phrase, false);
        }
    }

    /** A block's or item's lang key, and nothing else the relay might name. */
    private static final java.util.regex.Pattern FLOWER_KEY = java.util.regex.Pattern.compile("(?:block|item)\\.[a-z0-9_./-]{1,130}");
    private static final int MAX_FLOWER = 40;

    @Nullable
    static Honour parseHonour(JsonObject m) {
        if (!m.has("honour") || !m.get("honour").isJsonObject()) return null;
        return readHonour(m.getAsJsonObject("honour"));
    }

    /** One tribute's fields, cleaned; null when a name or the flower is missing. */
    @Nullable
    public static Honour readHonour(JsonObject o) {
        String name = LiveChatRules.clean(str(o, "name"), LiveChatRules.MAX_AUTHOR);
        String target = LiveChatRules.clean(str(o, "target"), LiveChatRules.MAX_AUTHOR);
        String flower = LiveChatRules.clean(str(o, "flower"), MAX_FLOWER);
        if (name.isBlank() || target.isBlank() || flower.isBlank()) return null;
        String key = str(o, "flowerKey");
        return new Honour(name, target, flower, FLOWER_KEY.matcher(key).matches() ? key : null,
            index(o, "verb"), index(o, "phrase"), flag(o, "newcomer"));
    }

    /**
     * Who left something on the streamer's train in the last twenty seconds (relay {@code live-chat-plants.js}): those
     * {@code names}, and {@code more} others. {@code target} is the streamer.
     */
    public record Left(List<String> names, int more, String target) {
        public Left {
            names = List.copyOf(names);
        }
    }

    private static final int MAX_LEFT_NAMES = 8;

    @Nullable
    static Left parseLeft(JsonObject m) {
        if (!m.has("left") || !m.get("left").isJsonObject()) return null;
        JsonObject o = m.getAsJsonObject("left");
        String target = LiveChatRules.clean(str(o, "target"), LiveChatRules.MAX_AUTHOR);
        List<String> names = new ArrayList<>();
        if (o.has("names") && o.get("names").isJsonArray()) {
            for (JsonElement el : o.getAsJsonArray("names")) {
                String name = el.isJsonPrimitive() ? LiveChatRules.clean(el.getAsString(), LiveChatRules.MAX_AUTHOR) : "";
                if (!name.isBlank() && names.size() < MAX_LEFT_NAMES) names.add(name);
            }
        }
        int more = Math.max(0, index(o, "more"));
        return target.isBlank() || names.isEmpty() && more == 0 ? null : new Left(names, more, target);
    }

    /** A small whole number, or -1 when {@code o} has none: the reader then shows the line's English. */
    private static int index(JsonObject o, String k) {
        if (!o.has(k) || !o.get(k).isJsonPrimitive() || !o.getAsJsonPrimitive(k).isNumber()) return -1;
        double d = o.get(k).getAsDouble();
        return d == Math.rint(d) && d >= 0 && d < 1000 ? (int) d : -1;
    }

    @Nullable
    static RestartNotice parseRestart(JsonObject m) {
        if (!m.has("restart") || !m.get("restart").isJsonObject()) return null;
        JsonObject o = m.getAsJsonObject("restart");
        long resumeBy = num(o, "resumeBy");
        long countdown = num(o, "countdown");
        boolean local = flag(o, "local");
        boolean resumed = flag(o, "resumed");
        int count = countdown > 0 && countdown < 100 ? (int) countdown : 0;
        if (resumeBy <= 0 && count == 0 && !local && !resumed) return null;
        return new RestartNotice(Math.max(0L, resumeBy), count, local, resumed);
    }

    private static boolean flag(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsJsonPrimitive().isBoolean() && o.get(key).getAsBoolean();
    }

    private static long num(JsonObject o, String key) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive() || !o.get(key).getAsJsonPrimitive().isNumber()) return 0L;
        return o.get(key).getAsLong();
    }

    static Moment parseMoment(JsonObject m) {
        if (!m.has("moment") || !m.get("moment").isJsonObject()) return null;
        JsonObject o = m.getAsJsonObject("moment");
        MomentKind kind = MomentKind.parse(str(o, "kind"));
        if (kind == null) return null;
        return new Moment(kind, LiveChatRules.clean(str(o, "title"), MAX_MOMENT_TITLE),
            LiveChatRules.clean(str(o, "excerpt"), MAX_MOMENT_EXCERPT));
    }

    /**
     * A Developer log request the relay attached to a chat line ({@code cmd: "log_request"}). The relay
     * only issues one for a verified Developer account. {@code target} is the player name asked, or
     * empty for "whoever is streaming"; {@code id} dedupes repeats across polls. {@code full} asks for
     * the whole session's logs ({@code /bug full}) rather than the usual tails.
     */
    public record LogRequest(String target, String id, boolean full) {
        public LogRequest(String target, String id) {
            this(target, id, false);
        }

        /** Whether this request is for the player {@code myName}, who is {@code streaming} or not. */
        public boolean isFor(String myName, boolean streaming) {
            if (target.isBlank()) return streaming;
            return target.equalsIgnoreCase(myName);
        }
    }

    /** The log request on a chat-line object, or null when it carries none. Package-private for tests. */
    @Nullable
    static LogRequest parseLogRequest(JsonObject m) {
        if (!m.has("cmd") || m.get("cmd").isJsonNull() || !"log_request".equals(m.get("cmd").getAsString())) return null;
        String id = m.has("reqId") && !m.get("reqId").isJsonNull() ? m.get("reqId").getAsString() : "";
        if (id.isBlank()) return null;
        String target = m.has("target") && !m.get("target").isJsonNull() ? m.get("target").getAsString().trim() : "";
        boolean full = m.has("full") && m.get("full").isJsonPrimitive() && m.get("full").getAsJsonPrimitive().isBoolean()
                && m.get("full").getAsBoolean();
        return new LogRequest(target, id, full);
    }

    /**
     * A chat poll: whether anyone is on air, the ring's head seq, the lines after {@code since}, and the
     * seqs of earlier lines removed since then ({@code deleted} — a Twitch mod deleted them).
     * {@code translatedBy}: the relay's id for the service translating this room just now, else null.
     */
    public record ChatPage(boolean live, long seq, List<ChatLine> lines, List<Long> deleted, List<LineReactions> reactions,
                           List<LineTranslations> translations, @Nullable String translatedBy) {
        public static final ChatPage EMPTY = new ChatPage(false, -1, List.of(), List.of(), List.of(), List.of(), null);

        public ChatPage(boolean live, long seq, List<ChatLine> lines, List<Long> deleted, List<LineReactions> reactions,
                        List<LineTranslations> translations) {
            this(live, seq, lines, deleted, reactions, translations, null);
        }

        public ChatPage(boolean live, long seq, List<ChatLine> lines, List<Long> deleted, List<LineReactions> reactions) {
            this(live, seq, lines, deleted, reactions, List.of());
        }

        public ChatPage(boolean live, long seq, List<ChatLine> lines) {
            this(live, seq, lines, List.of(), List.of());
        }

        public ChatPage(boolean live, long seq, List<ChatLine> lines, List<Long> deleted) {
            this(live, seq, lines, deleted, List.of());
        }
    }

    /** The current Discord reactions on an earlier chat line ({@code line} = its seq), and what changed. */
    public record LineReactions(long line, List<ChatReaction> list, @Nullable ChatReactionEvent event) {}

    /**
     * The relay's translations of an earlier chat line ({@code line} = its seq): locale → text, for the
     * languages the room's readers asked for. Arrives a poll or two after the line, while the Live
     * Translations reward is on.
     */
    public record LineTranslations(long line, Map<String, String> tr, @Nullable String src) {
        public LineTranslations {
            tr = Map.copyOf(tr);
        }

        public LineTranslations(long line, Map<String, String> tr) {
            this(line, tr, null);
        }
    }

    /** A translation map's keys: the mod's locale codes ({@code zh_cn}); anything else is dropped. */
    private static final Pattern LOCALE_KEY = Pattern.compile("[a-z]{2,3}_[a-z0-9]{2,4}");
    /** A language tag as the relay sends it: {@code es}, {@code zh-cn}. */
    private static final Pattern LANGUAGE_TAG = Pattern.compile("[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8}){0,2}");
    /** Most languages a line is read in at once; a longer map is cut, not refused. */
    static final int MAX_TRANSLATIONS = 32;

    /** A chat page's {@code translatedBy}: a short lower-case id, else null. Package-private for tests. */
    @Nullable
    static String parseTranslatedBy(JsonObject b) {
        if (!b.has("translatedBy") || !b.get("translatedBy").isJsonPrimitive()) return null;
        String id = b.get("translatedBy").getAsString();
        return id.matches("[a-z0-9_]{1,24}") ? id : null;
    }

    /** The {@code translations} array of a chat page; malformed entries are skipped. Package-private for tests. */
    static List<LineTranslations> parseTranslations(JsonObject b) {
        if (!b.has("translations") || !b.get("translations").isJsonArray()) return List.of();
        List<LineTranslations> out = new ArrayList<>();
        for (JsonElement el : b.getAsJsonArray("translations")) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            if (!o.has("line") || !o.get("line").isJsonPrimitive() || !o.get("line").getAsJsonPrimitive().isNumber()) continue;
            Map<String, String> tr = parseTr(o);
            if (tr != null) out.add(new LineTranslations(o.get("line").getAsLong(), tr, parseSrc(o)));
        }
        return List.copyOf(out);
    }

    /** The {@code src} of a message or a translations entry: a language tag, else null. Package-private for tests. */
    @Nullable
    static String parseSrc(JsonObject o) {
        if (!o.has("src") || !o.get("src").isJsonPrimitive() || !o.get("src").getAsJsonPrimitive().isString()) return null;
        String src = o.get("src").getAsString();
        return LANGUAGE_TAG.matcher(src).matches() ? src : null;
    }

    /**
     * The {@code tr} object of a message or a translations entry: cleaned the same way as content (no
     * § codes, control chars or line breaks, capped), bad keys and blank values dropped. Null when
     * nothing usable is left. Package-private for tests.
     */
    @Nullable
    static Map<String, String> parseTr(JsonObject o) {
        if (!o.has("tr") || !o.get("tr").isJsonObject()) return null;
        Map<String, String> tr = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("tr").entrySet()) {
            if (tr.size() >= MAX_TRANSLATIONS) break;
            if (!LOCALE_KEY.matcher(e.getKey()).matches()) continue;
            JsonElement v = e.getValue();
            if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) continue;
            String text = LiveChatRules.clean(v.getAsString(), LiveChatRules.MAX_CONTENT);
            if (!text.isBlank()) tr.put(e.getKey(), text);
        }
        return tr.isEmpty() ? null : Map.copyOf(tr);
    }

    /** The {@code reactions} array of a chat page; malformed entries are skipped. Package-private for tests. */
    static List<LineReactions> parseReactions(JsonObject b) {
        if (!b.has("reactions") || !b.get("reactions").isJsonArray()) return List.of();
        List<LineReactions> out = new ArrayList<>();
        for (JsonElement el : b.getAsJsonArray("reactions")) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            if (!o.has("line") || !o.get("line").isJsonPrimitive()) continue;
            List<ChatReaction> list = new ArrayList<>();
            if (o.has("list") && o.get("list").isJsonArray()) {
                for (JsonElement re : o.getAsJsonArray("list")) {
                    if (!re.isJsonObject() || list.size() >= ChatReactionCodec.MAX_EMOJI) continue;
                    JsonObject r = re.getAsJsonObject();
                    String name = str(r, "name");
                    if (name.isBlank()) continue;
                    List<String> users = new ArrayList<>();
                    if (r.has("users") && r.get("users").isJsonArray()) {
                        for (JsonElement u : r.getAsJsonArray("users")) {
                            if (u.isJsonPrimitive()) users.add(LiveChatRules.clean(u.getAsString(), 32));
                        }
                    }
                    int count = r.has("count") && r.get("count").isJsonPrimitive() ? r.get("count").getAsInt() : users.size();
                    boolean animated = r.has("animated") && r.get("animated").isJsonPrimitive() && r.get("animated").getAsBoolean();
                    list.add(new ChatReaction(name, str(r, "id"), animated, Math.max(count, users.size()), users));
                }
            }
            ChatReactionEvent event = null;
            if (o.has("event") && o.get("event").isJsonObject()) {
                JsonObject e = o.getAsJsonObject("event");
                event = new ChatReactionEvent(str(e, "action"), str(e, "name"), str(e, "id"),
                    LiveChatRules.clean(str(e, "userName"), 32));
            }
            out.add(new LineReactions(o.get("line").getAsLong(), List.copyOf(list), event));
        }
        return List.copyOf(out);
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    /**
     * A smaller copy of the stream the relay's renditions worker has ready: {@code width} pixels
     * wide (16:9), at its own playlist URL. The source stream is not a variant.
     */
    public record Variant(int width, int height, String playlistUrl) {}

    /**
     * What a viewer sees. {@code variants} are the ready renditions, smallest first — empty from an
     * older relay or while the worker is off, stale or warming up.
     */
    public record Status(boolean live, @Nullable String session, @Nullable String playlistUrl,
                         @Nullable String streamer, int viewers, int cap, boolean slot,
                         @Nullable String replayUrl, boolean ended, List<Variant> variants, @Nullable String twitchLogin,
                         @Nullable Status second, @Nullable String channel, @Nullable Mic mic) {
        public static final Status OFFLINE = new Status(false, null, null, null, 0, 0, true, null, false, List.of(), null, null);

        public Status(boolean live, @Nullable String session, @Nullable String playlistUrl, @Nullable String streamer, int viewers,
                      int cap, boolean slot, @Nullable String replayUrl, boolean ended, List<Variant> variants,
                      @Nullable String twitchLogin, @Nullable Status second, @Nullable String channel) {
            this(live, session, playlistUrl, streamer, viewers, cap, slot, replayUrl, ended, variants, twitchLogin, second, channel, null);
        }

        public Status(boolean live, @Nullable String session, @Nullable String playlistUrl, @Nullable String streamer, int viewers,
                      int cap, boolean slot, @Nullable String replayUrl, boolean ended, List<Variant> variants,
                      @Nullable String twitchLogin, @Nullable Status second) {
            this(live, session, playlistUrl, streamer, viewers, cap, slot, replayUrl, ended, variants, twitchLogin, second, null);
        }

        public Status(boolean live, @Nullable String session, @Nullable String playlistUrl, @Nullable String streamer, int viewers,
                      int cap, boolean slot, @Nullable String replayUrl, boolean ended, List<Variant> variants) {
            this(live, session, playlistUrl, streamer, viewers, cap, slot, replayUrl, ended, variants, null, null);
        }

        public Status(boolean live, @Nullable String session, @Nullable String playlistUrl, @Nullable String streamer, int viewers,
                      int cap, boolean slot, @Nullable String replayUrl, boolean ended, List<Variant> variants, @Nullable String twitchLogin) {
            this(live, session, playlistUrl, streamer, viewers, cap, slot, replayUrl, ended, variants, twitchLogin, null);
        }

        /**
         * The second stream (Two Streams reward) while both are on air: a status of its own, never
         * carrying a {@code second} itself. Null from an older relay, or while only one player is live.
         */
        public @Nullable Status second() {
            return second;
        }

        /** The streamer's microphone, from the status's {@code mic} block; null from an older relay. */
        public @Nullable Mic mic() {
            return mic;
        }

        /**
         * The relay slot this stream is on ({@code main} / {@code second}): its chat room. Null from an
         * older relay; {@link #CHANNEL_MAIN} for the primary and {@link #CHANNEL_SECOND} for its second
         * are the fallbacks ({@link #roomOf}).
         */
        public @Nullable String channel() {
            return channel;
        }

        /** What a TV tuned to the second stream shows: the second stream while there is one, else this (the first). */
        public Status secondOrThis() {
            return second != null && second.live() ? second : this;
        }

        /**
         * The playlist to decode at {@code decodeWidth}: the smallest variant at least that wide, else
         * the source. A variant narrower than the decode would be upscaled — never picked.
         */
        public @Nullable String mediaUrlFor(int decodeWidth) {
            for (Variant v : variants) {
                if (v.width() >= decodeWidth) return v.playlistUrl();
            }
            return playlistUrl;
        }
    }

    /**
     * {@code variants[]} from a status body: even positive widths with an {@code .m3u8} playlist on
     * https (or on plain http only when the source playlist itself is — a local relay with a
     * stand-in bucket), sorted by width.
     */
    static List<Variant> parseVariants(JsonObject body, String sourcePlaylistUrl) {
        if (body == null || !body.has("variants") || !body.get("variants").isJsonArray()) return List.of();
        boolean plainHttpOk = sourcePlaylistUrl != null && sourcePlaylistUrl.startsWith("http://");
        List<Variant> out = new ArrayList<>();
        for (JsonElement e : body.getAsJsonArray("variants")) {
            if (!e.isJsonObject()) continue;
            JsonObject v = e.getAsJsonObject();
            if (!v.has("width") || !v.has("playlistUrl") || !v.get("width").isJsonPrimitive() || !v.get("playlistUrl").isJsonPrimitive()) continue;
            int width;
            try { width = v.get("width").getAsInt(); } catch (RuntimeException ex) { continue; }
            String url = v.get("playlistUrl").getAsString();
            boolean scheme = url.startsWith("https://") || (plainHttpOk && url.startsWith("http://"));
            if (width <= 0 || width % 2 != 0 || !scheme || !url.endsWith(".m3u8")) continue;
            int height = v.has("height") && v.get("height").isJsonPrimitive() ? v.get("height").getAsInt() : Math.round(width * 9f / 16f);
            out.add(new Variant(width, height, url));
        }
        out.sort(Comparator.comparingInt(Variant::width));
        return List.copyOf(out);
    }

    private static String base() {
        return DungeonTrain.relayBaseUrl();
    }

    /**
     * Take the channel. This mod always asks to be told who holds it first ({@code confirmFlow}: a 409
     * the claim reads with {@link LiveTakeoverClient#parseBlocked}); {@code takeover} is the player's
     * "Take over" past the holder's protected minutes, {@code ticket} an approved takeover vote's pass,
     * {@code takeoverTicket} a won dead streamer's takeover ({@link #acceptTakeover}). Either ticket carries
     * the claim past the relay's tenure check, once.
     * {@code mic}: this client can stream a microphone (support on and a capture device listed); the
     * reply's {@code mic} says whether it may ({@link #parseMic}).
     * {@code streamOff}: the ids of the platforms the player keeps their stream off.
     */
    public static CompletableFuture<Result> claim(UUID uuid, String name, String eyeId,
                                                  LiveClaimInfo info, @Nullable Life life,
                                                  boolean takeover, @Nullable String ticket,
                                                  @Nullable String takeoverTicket, boolean mic, List<String> streamOff) {
        return post("/live/claim", withStreamOff(claimBody(uuid, name, eyeId, info, life, takeover, ticket, takeoverTicket, mic), streamOff));
    }

    /**
     * {@code body} saying which platforms this stream must not go to. The relay already has the player's switches
     * (PublicPostsRelay); they travel with the claim too so one that never arrived can't let a stream through.
     */
    static JsonObject withStreamOff(JsonObject body, List<String> streamOff) {
        JsonArray off = new JsonArray();
        streamOff.forEach(off::add);
        body.add("streamOff", off);
        return body;
    }

    /** The claim's request body. Package-private for tests. */
    static JsonObject claimBody(UUID uuid, String name, String eyeId, @Nullable LiveClaimInfo info, @Nullable Life life,
                                boolean takeover, @Nullable String ticket, @Nullable String takeoverTicket, boolean mic) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid.toString());
        body.addProperty("name", name);
        body.addProperty("confirmFlow", true);
        if (takeover) body.addProperty("takeover", true);
        if (ticket != null && !ticket.isEmpty()) body.addProperty("ticket", ticket);
        if (takeoverTicket != null && !takeoverTicket.isEmpty()) body.addProperty("takeoverTicket", takeoverTicket);
        // Which life this stream is in, for the one-life "Longest Stream" board. A death ends the
        // stream, so a session never spans two lives.
        if (life != null) {
            body.addProperty("lifeId", life.lifeId());
            body.addProperty("freePlay", life.freePlay());
        }
        // One id per Live Eye item: the relay's #live-eye post tells a relog from a new Live Eye by it.
        if (eyeId != null && !eyeId.isEmpty()) body.addProperty("eyeId", eyeId);
        // For the #live-eye post's streamer line: version + survey freshness dot, and Live Chat on/off.
        if (info != null) {
            if (!info.version().isEmpty()) body.addProperty("version", info.version());
            body.addProperty("versionDot", info.versionDot());
            body.addProperty("chat", info.chat());
        }
        body.addProperty("mic", mic);
        return body;
    }

    /**
     * The relay's word on this streamer's microphone, from a claim reply's {@code mic}: {@code allowed}
     * false = barred from the mic (no mic track at all); {@code twitch} = the mic also reaches Twitch
     * (shown only; the relay picks the track it forwards).
     */
    public record MicPolicy(boolean allowed, boolean twitch) {
        public static final MicPolicy DEFAULT = new MicPolicy(true, false);
    }

    /** A claim reply's {@code mic}; an older relay that sends none (or a malformed one) allows it, without Twitch. */
    public static MicPolicy parseMic(Result r) {
        JsonObject body = r.body();
        if (body == null || !body.has("mic") || !body.get("mic").isJsonObject()) return MicPolicy.DEFAULT;
        JsonObject m = body.getAsJsonObject("mic");
        return new MicPolicy(bool(m, "allowed", true), bool(m, "twitch", false));
    }

    /**
     * A heartbeat reply's {@code mic.track}: whether the relay counts this stream's mic track. Null from a
     * relay too old to say (or a reply without {@code mic}).
     */
    @Nullable
    public static Boolean parseMicTrack(Result r) {
        JsonObject body = r.body();
        if (body == null || !body.has("mic") || !body.get("mic").isJsonObject()) return null;
        JsonObject m = body.getAsJsonObject("mic");
        if (!m.has("track") || !m.get("track").isJsonPrimitive() || !m.getAsJsonPrimitive("track").isBoolean()) return null;
        return m.get("track").getAsBoolean();
    }

    private static boolean bool(JsonObject o, String key, boolean absent) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive() || !o.getAsJsonPrimitive(key).isBoolean()) return absent;
        return o.get(key).getAsBoolean();
    }

    @Nullable
    public static Claim parseClaim(Result r) {
        if (!r.ok()) return null;
        String session = r.str("session"), token = r.str("token"), url = r.str("playlistUrl");
        if (session.isEmpty() || token.isEmpty() || url.isEmpty()) return null;
        String prev = r.str("prevName");
        int segment = intIn(r.body(), "segmentSeconds", MIN_SEGMENT_SECONDS, MAX_SEGMENT_SECONDS);
        int list = segment == 0 ? 0 : intIn(r.body(), "listSize", MIN_LIST_SIZE, MAX_LIST_SIZE);
        int keyframe = intIn(r.body(), "keyframeSeconds", MIN_KEYFRAME_SECONDS, MAX_KEYFRAME_SECONDS);
        return new Claim(session, token, url, prev.isEmpty() ? null : prev, parseTwitch(r.body()), segment, list, keyframe, r.str("channel"),
            parseOutputs(r.body()), parseVideo(r.body()));
    }

    /** A claim's {@code video} object, or null when absent, malformed, odd-width or out of range (the stream keeps its own size). */
    @Nullable
    static Video parseVideo(@Nullable JsonObject body) {
        if (body == null || !body.has("video") || !body.get("video").isJsonObject()) return null;
        JsonObject v = body.getAsJsonObject("video");
        int width = intIn(v, "width", MIN_VIDEO_WIDTH, MAX_VIDEO_WIDTH);
        int kbps = intIn(v, "kbps", MIN_VIDEO_KBPS, MAX_VIDEO_KBPS);
        return width == 0 || width % 2 != 0 || kbps == 0 ? null : new Video(width, kbps);
    }

    /** A whole number field within {@code [min, max]}, else 0 (absent, malformed or out of range). */
    static int intIn(@Nullable JsonObject body, String key, int min, int max) {
        if (body == null || !body.has(key) || !body.get(key).isJsonPrimitive() || !body.getAsJsonPrimitive(key).isNumber()) return 0;
        double v = body.get(key).getAsDouble();
        return v == Math.rint(v) && v >= min && v <= max ? (int) v : 0;
    }

    /** The {@code twitch} object of a claim or status, or null when absent/malformed. The login is checked against Twitch's own alphabet. */
    @Nullable
    static Twitch parseTwitch(@Nullable JsonObject body) {
        if (body == null || !body.has("twitch") || !body.get("twitch").isJsonObject()) return null;
        JsonObject t = body.getAsJsonObject("twitch");
        String login = t.has("login") && t.get("login").isJsonPrimitive() ? t.get("login").getAsString().toLowerCase() : "";
        if (!login.matches("[a-z0-9_]{3,25}")) return null;
        return new Twitch(login, "https://twitch.tv/" + login,
            t.has("restream") && t.get("restream").isJsonPrimitive() && t.get("restream").getAsBoolean(),
            t.has("setTitle") && t.get("setTitle").isJsonPrimitive() && t.get("setTitle").getAsBoolean());
    }

    public static CompletableFuture<Result> presign(String token, List<String> files) {
        return presign(token, files, false, false);
    }

    /**
     * The heartbeat too: {@code micOn} is whether the streamer's mic is heard right now, {@code micTrack}
     * whether the stream carries a mic track (from the start, or added mid-stream: the relay then counts
     * it and says so in the reply's {@code mic.track}, {@link #parseMicTrack}).
     */
    public static CompletableFuture<Result> presign(String token, List<String> files, boolean micOn, boolean micTrack) {
        return post("/live/presign", presignBody(token, files, micOn, micTrack));
    }

    static JsonObject presignBody(String token, List<String> files, boolean micOn, boolean micTrack) {
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        JsonArray arr = new JsonArray();
        files.forEach(arr::add);
        body.add("files", arr);
        body.addProperty("micOn", micOn);
        // Only ever true here: the relay counts a track once and never takes it back.
        if (micTrack) body.addProperty("mic", true);
        return body;
    }

    /** file name → signed PUT, in request order; empty on a malformed reply. */
    public static Map<String, SignedPut> parsePresign(Result r) {
        Map<String, SignedPut> out = new LinkedHashMap<>();
        // The same routes ride the presign heartbeat, so a streamer hears them without a TV polling status.
        LiveRoutes.noteReply(r, DungeonTrain.isDevBuild());
        if (!r.ok() || !r.body().has("urls") || !r.body().get("urls").isJsonObject()) return out;
        for (Map.Entry<String, JsonElement> e : r.body().getAsJsonObject("urls").entrySet()) {
            if (!e.getValue().isJsonObject()) continue;
            JsonObject o = e.getValue().getAsJsonObject();
            if (!o.has("url")) continue;
            // Only an https PUT target (or loopback http, a local relay's stand-in bucket).
            if (!LiveUrls.allowed(o.get("url").getAsString(), "")) continue;
            Map<String, String> headers = new LinkedHashMap<>();
            if (o.has("headers") && o.get("headers").isJsonObject()) {
                for (Map.Entry<String, JsonElement> h : o.getAsJsonObject("headers").entrySet()) {
                    headers.put(h.getKey(), h.getValue().getAsString());
                }
            }
            long exp = o.has("expiresAt") ? o.get("expiresAt").getAsLong() : 0L;
            out.put(e.getKey(), new SignedPut(o.get("url").getAsString(), headers, exp));
        }
        return out;
    }

    /**
     * How many are watching, from a presign reply's {@code viewers.total} — players at TVs or wearing
     * one plus website viewers, never the streamer. −1 when the relay sent no count (an older relay).
     */
    public static int parseViewerCount(Result r) {
        if (!r.ok() || !r.body().has("viewers") || !r.body().get("viewers").isJsonObject()) return -1;
        JsonObject v = r.body().getAsJsonObject("viewers");
        try {
            return v.has("total") ? Math.max(0, v.get("total").getAsInt()) : -1;
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /**
     * The longest watchers of the streamer's life so far, from a presign or stop reply's
     * {@code crowd.top} (dp-relay live-crowd.js), longest first, up to {@link #CROWD_MAX}. Empty against an older relay or a
     * malformed reply; malformed entries are skipped.
     */
    /** How many watchers the relay sends; the mod ranks its own podium from them plus the chat. */
    static final int CROWD_MAX = 10;

    public static List<LiveLifeStats.Watcher> parseCrowd(Result r) {
        if (!r.ok() || !r.body().has("crowd") || !r.body().get("crowd").isJsonObject()) return List.of();
        JsonObject crowd = r.body().getAsJsonObject("crowd");
        if (!crowd.has("top") || !crowd.get("top").isJsonArray()) return List.of();
        List<LiveLifeStats.Watcher> out = new ArrayList<>();
        for (JsonElement e : crowd.getAsJsonArray("top")) {
            if (!e.isJsonObject() || out.size() >= CROWD_MAX) continue;
            JsonObject o = e.getAsJsonObject();
            try {
                long seconds = o.has("seconds") ? o.get("seconds").getAsLong() : 0;
                String source = o.has("source") && o.get("source").isJsonPrimitive() ? o.get("source").getAsString() : "";
                if (seconds <= 0 || !("game".equals(source) || "web".equals(source))) continue;
                String name = o.has("name") && o.get("name").isJsonPrimitive() ? o.get("name").getAsString() : null;
                String uuid = o.has("uuid") && o.get("uuid").isJsonPrimitive() ? o.get("uuid").getAsString() : null;
                if (uuid != null && !uuid.matches("[0-9a-fA-F]{32}")) uuid = null;
                out.add(new LiveLifeStats.Watcher(name == null || name.isBlank() ? null : name, uuid, source, seconds));
            } catch (RuntimeException ignored) {
                // a bad entry is skipped, the rest still show
            }
        }
        return List.copyOf(out);
    }

    /**
     * The stream's Discord chat after {@code since} (a seq; negative = just the head, no backlog), on
     * {@code base} — the streamer's own relay or the viewer channel's.
     */
    public static CompletableFuture<Result> chat(String base, long since) {
        return chat(base, since, null);
    }

    /**
     * {@link #chat(String, long)} in one stream's room ({@code room} = its slot, Two Streams); null asks for
     * the primary stream's room, the one room there always was.
     */
    public static CompletableFuture<Result> chat(String base, long since, @Nullable String room) {
        return chat(base, since, room, null);
    }

    /**
     * As {@link #chat(String, long, String)}, naming the language this reader reads ({@code lang}, a Minecraft
     * locale code such as {@code zh_cn}) so the relay knows which languages the room is read in (Live
     * Translations); null, or anything not a locale code, sends none.
     */
    public static CompletableFuture<Result> chat(String base, long since, @Nullable String room, @Nullable String lang) {
        return chat(base, since, room, lang, null);
    }

    /**
     * As {@link #chat(String, long, String, String)}, also naming the other languages this reader reads
     * ({@code reads}, comma-separated locale codes) so the relay skips translating lines written in them.
     */
    public static CompletableFuture<Result> chat(String base, long since, @Nullable String room, @Nullable String lang,
                                                 @Nullable String reads) {
        String path = withStreamerDeath(chatPath(since, room, lang, reads));
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + path))
            .timeout(RELAY_TIMEOUT).header("Accept", "application/json").GET().build();
        return send(RELAY, req, true);
    }

    /**
     * The relay's chat source catalog on {@code base} ({@code GET /live/chat/sources}: each bridged source's label,
     * colour and icon path). An older relay answers 404, and every source then keeps this build's own look.
     */
    public static CompletableFuture<Result> chatSources(String base) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/live/chat/sources"))
            .timeout(RELAY_TIMEOUT).header("Accept", "application/json").GET().build();
        return send(RELAY, req, true);
    }

    /** The chat read path: {@code since} when known, {@code room} when one stream's room is named. Pure. */
    static String chatPath(long since, @Nullable String room) {
        return chatPath(since, room, null);
    }

    /** {@link #chatPath(long, String)} plus {@code lang=} when {@code lang} is a locale code. Pure. */
    static String chatPath(long since, @Nullable String room, @Nullable String lang) {
        return chatPath(since, room, lang, null);
    }

    /** {@link #chatPath(long, String, String)} plus {@code reads=}: only the locale codes in it, and only with a {@code lang}. Pure. */
    static String chatPath(long since, @Nullable String room, @Nullable String lang, @Nullable String reads) {
        StringBuilder path = new StringBuilder("/live/chat");
        char sep = '?';
        if (since >= 0) {
            path.append(sep).append("since=").append(since);
            sep = '&';
        }
        if (room != null) {
            path.append(sep).append("room=").append(java.net.URLEncoder.encode(room, java.nio.charset.StandardCharsets.UTF_8));
            sep = '&';
        }
        if (lang != null && LOCALE_KEY.matcher(lang).matches()) {
            path.append(sep).append("lang=").append(lang);
            String codes = reads == null ? "" : java.util.Arrays.stream(reads.split(","))
                .map(String::strip).filter(c -> LOCALE_KEY.matcher(c).matches()).distinct()
                .collect(java.util.stream.Collectors.joining(","));
            if (!codes.isEmpty()) path.append("&reads=").append(codes);
        }
        return path.toString();
    }

    /**
     * {@code streamerDeath=1}: this mod can word the streamer's own death. The relay sends an older one that line as
     * plain English, or it would say they died watching the stream.
     */
    static String withStreamerDeath(String path) {
        return path + (path.indexOf('?') < 0 ? "?" : "&") + "streamerDeath=1";
    }

    /** Adds {@code room} to a chat request body when one is named; with one stream up there is none. */
    static JsonObject withRoom(JsonObject body, @Nullable String room) {
        if (room != null) body.addProperty("room", room);
        return body;
    }

    /** Post one in-game line into the stream's Discord chat as this player. */
    public static CompletableFuture<Result> chatSend(String base, UUID uuid, String name, String content) {
        return chatSend(base, uuid, name, content, 1, null);
    }

    /** {@link #chatSend(String, UUID, String, String)} into one stream's room ({@link #chat(String, long, String)}). */
    public static CompletableFuture<Result> chatSend(String base, UUID uuid, String name, String content, @Nullable String room) {
        return chatSend(base, uuid, name, content, 1, room);
    }

    /**
     * {@link #chatSend(String, UUID, String, String)} with the Vote Weight perk's {@code weight}, sent
     * only above 1: the relay counts a takeover vote line that many times (an older relay once).
     */
    public static CompletableFuture<Result> chatSend(String base, UUID uuid, String name, String content, int weight) {
        return chatSend(base, uuid, name, content, weight, null);
    }

    /** Both: a weighted line into one stream's room. */
    public static CompletableFuture<Result> chatSend(String base, UUID uuid, String name, String content, int weight,
                                                     @Nullable String room) {
        return post(base, "/live/chat/send", chatSendBody(uuid, name, content, weight, room));
    }

    /**
     * A line with an emoji for the streamer's train: the reply's {@code plant} says what came of it. {@code only}: the
     * message is nothing else and was held back here, so the relay does not post it.
     */
    public static CompletableFuture<Result> chatSendPlant(String base, UUID uuid, String name, String content,
                                                          @Nullable String room, boolean only) {
        return post(base, "/live/chat/send", chatSendPlantBody(uuid, name, content, room, only));
    }

    static JsonObject chatSendPlantBody(UUID uuid, String name, String content, @Nullable String room, boolean only) {
        JsonObject body = chatSendBody(uuid, name, content, room);
        body.addProperty("plants", 1);
        if (only) body.addProperty("plantOnly", true);
        return body;
    }

    /** One snowman for a whole chat this often. */
    public static final int SNOWMAN_EVERY_MS = 5 * 60 * 1000;

    /** The streamer's game tells the relay who still has something ahead of them, and how long until the next snowman. */
    public static CompletableFuture<Result> chatPlants(String token, List<String> waiting, int snowmanMs) {
        return post("/live/chat/plants", chatPlantsBody(token, waiting, snowmanMs));
    }

    static JsonObject chatPlantsBody(String token, List<String> waiting, int snowmanMs) {
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        com.google.gson.JsonArray keys = new com.google.gson.JsonArray();
        waiting.forEach(keys::add);
        body.add("waiting", keys);
        body.addProperty("snowmanMs", snowmanMs);
        return body;
    }

    /** A chat poll's word on emoji for the train: whether senders are answered, and those sent without a chat line. */
    public record PlantNotices(boolean answered, List<ChatLine> plants) {
        public static final PlantNotices NONE = new PlantNotices(false, List.of());
    }

    public static PlantNotices parsePlantNotices(Result r) {
        if (!r.ok() || !flag(r.body(), "plantReplies")) return PlantNotices.NONE;
        List<ChatLine> plants = new ArrayList<>();
        if (r.body().has("plants") && r.body().get("plants").isJsonArray()) {
            for (JsonElement el : r.body().getAsJsonArray("plants")) {
                if (!el.isJsonObject()) continue;
                JsonObject o = el.getAsJsonObject();
                String uuid = str(o, "uuid");
                String name = LiveChatRules.clean(str(o, "author"), LiveChatRules.MAX_AUTHOR);
                if (uuid.isBlank() || name.isBlank()) continue;
                plants.add(new ChatLine(millis(o, "seq"), 0L, name, uuid, LiveChatRules.clean(str(o, "content"), LiveChatRules.MAX_CONTENT), Source.GAME));
            }
        }
        return new PlantNotices(true, List.copyOf(plants));
    }

    /** A whole number field, 0 when there is none. */
    public static long millis(JsonObject o, String key) {
        return num(o, key);
    }

    /**
     * {@code POST /live/chat/report}: this Discord-linked player reports line {@code seq} of {@code room} (a Kick or
     * Twitch line) as a bot. {@code key} is the report key from their link ({@code ReportKeyStore}); the relay checks it
     * and deletes the line as an admin's delete does.
     */
    public static CompletableFuture<Result> chatReport(String base, String uuid, String key, @Nullable String room, long seq) {
        return post(base, "/live/chat/report", chatReportBody(uuid, key, room, seq));
    }

    static JsonObject chatReportBody(String uuid, String key, @Nullable String room, long seq) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        body.addProperty("key", key);
        if (room != null) body.addProperty("room", room);
        body.addProperty("line", seq);
        return body;
    }

    /**
     * The streamer on air (their upload {@code token}) deletes Kick or Twitch line {@code seq} of their own stream's
     * room. The relay picks the room from the token, and refuses with 409 wrong_room when {@code room} (where the line
     * was read; null with one stream up) is another. 200 {@code {ok, source, upstream}}; 403 forbidden | not_deletable;
     * 404 no_line (or an older relay); 429 rate_limited.
     */
    public static CompletableFuture<Result> chatStreamerDelete(String base, String token, @Nullable String room, long seq) {
        return post(base, "/live/chat/streamer-delete", chatStreamerDeleteBody(token, room, seq));
    }

    static JsonObject chatStreamerDeleteBody(String token, @Nullable String room, long seq) {
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        body.addProperty("line", seq);
        return withRoom(body, room);
    }

    static JsonObject chatSendBody(UUID uuid, String name, String content, @Nullable String room) {
        return chatSendBody(uuid, name, content, 1, room);
    }

    /** The chat line's request body. Package-private for tests. */
    static JsonObject chatSendBody(UUID uuid, String name, String content, int weight) {
        return chatSendBody(uuid, name, content, weight, null);
    }

    static JsonObject chatSendBody(UUID uuid, String name, String content, int weight, @Nullable String room) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid.toString());
        body.addProperty("name", name);
        body.addProperty("content", content);
        if (weight > 1) body.addProperty("weight", weight);
        return withRoom(body, room);
    }

    /**
     * This TV watcher died in the room: {@code text} vanilla's death message in English (for the website,
     * Discord and Twitch), {@code message} the same message as component JSON (null to send text only).
     * {@code life} is the one that ended, for the flowers' one-life board. 200 {@code posted}; 409 not_live; 404 from an
     * older relay.
     */
    public static CompletableFuture<Result> chatDied(String base, UUID uuid, String name, String text,
                                                     @Nullable JsonObject message, @Nullable String room, @Nullable Life life) {
        return post(base, "/live/chat/died", chatDiedBody(uuid, name, text, message, room, life));
    }

    static JsonObject chatDiedBody(UUID uuid, String name, String text, @Nullable JsonObject message, @Nullable String room,
                                   @Nullable Life life) {
        JsonObject body = withLife(new JsonObject(), life);
        withRoom(body, room);
        body.addProperty("uuid", uuid.toString());
        body.addProperty("name", name);
        body.addProperty("text", text);
        if (message != null) body.add("message", message);
        return body;
    }

    /** {@code body} with the life it happened in, for the relay's one-life boards; unchanged when there is none to say. */
    private static JsonObject withLife(JsonObject body, @Nullable Life life) {
        if (life == null || life.lifeId().isEmpty()) return body;
        body.addProperty("lifeId", life.lifeId());
        body.addProperty("freePlay", life.freePlay());
        body.addProperty("version", life.version());
        return body;
    }

    /**
     * This player planted {@code flower} (English, {@code flowerKey} its lang key) for {@code target}, whose death the
     * room was told as line {@code line}; {@code life} is the planter's, for their one-life board. 200 {@code posted}, false when the relay would not tell it; 404 from an older relay.
     */
    public static CompletableFuture<Result> chatHonour(String base, UUID uuid, String name, String target, long line,
                                                       String flower, String flowerKey, @Nullable String room,
                                                       @Nullable Life life) {
        return post(base, "/live/chat/honour", chatHonourBody(uuid, name, target, line, flower, flowerKey, room, life));
    }

    static JsonObject chatHonourBody(UUID uuid, String name, String target, long line, String flower, String flowerKey,
                                     @Nullable String room, @Nullable Life life) {
        JsonObject body = withLife(new JsonObject(), life);
        body.addProperty("uuid", uuid.toString());
        body.addProperty("name", name);
        body.addProperty("target", target);
        body.addProperty("line", line);
        body.addProperty("flower", flower);
        body.addProperty("flowerKey", flowerKey);
        return withRoom(body, room);
    }

    /**
     * Share one of the streamer's moments into the stream's chat. {@code token} (the stream's upload
     * token) proves the poster is on air; the relay names them from its claim. {@code png} may be null
     * (no image, or not a photo).
     */
    public static CompletableFuture<Result> chatMoment(String base, String token, MomentKind kind, String title,
                                                       String excerpt, @Nullable byte[] png) {
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        body.addProperty("kind", kind.wire);
        if (!title.isEmpty()) body.addProperty("title", title);
        if (!excerpt.isEmpty()) body.addProperty("excerpt", excerpt);
        if (png != null && png.length > 0) body.addProperty("image", java.util.Base64.getEncoder().encodeToString(png));
        return post(base, "/live/chat/moment", body);
    }

    /**
     * A TV viewer who has never streamed joined the chat (the relay's {@code joins[]}, streamer only):
     * {@code joinId} is what the streamer gifts. {@code uuid} is dashes-stripped, lower-case.
     */
    public record GiftJoin(long seq, String joinId, String uuid, String name, String reason, int etaMinutes) {
        /** {@code reason} the relay puts on a close-call join ({@code POST /live/closecall}). */
        public static final String CLOSE_CALL = "close_call";

        public GiftJoin(long seq, String joinId, String uuid, String name) {
            this(seq, joinId, uuid, name, "", 0);
        }

        /** A player a few minutes from a rare challenge, not a TV viewer who joined the chat. */
        public boolean closeCall() {
            return CLOSE_CALL.equals(reason);
        }
    }

    /**
     * The streamer {@code from} offered the viewer {@code target} a Live Eye (the relay's {@code gifts[]}).
     * {@code all}: offered to everyone watching at once ({@code /liveeye gift all}); the first to accept gets it.
     */
    public record GiftOffer(long seq, String giftId, String target, String from, boolean all) {
        public GiftOffer(long seq, String giftId, String target, String from) {
            this(seq, giftId, target, from, false);
        }
    }

    /** A chat poll's gift notices; both empty on any failure or from an older relay. */
    public record GiftNotices(List<GiftJoin> joins, List<GiftOffer> gifts) {
        public static final GiftNotices EMPTY = new GiftNotices(List.of(), List.of());
    }

    /** A joinId / giftId as the relay mints them; anything else is dropped before it reaches a command. */
    private static final java.util.regex.Pattern GIFT_ID = java.util.regex.Pattern.compile("[jg]-[A-Za-z0-9_-]{8,24}");

    /** Whether {@code id} has the shape of a relay join or gift id. */
    public static boolean isGiftId(@Nullable String id) {
        return id != null && GIFT_ID.matcher(id).matches();
    }

    /** The {@code joins} / {@code gifts} arrays of a chat poll; malformed entries are skipped. */
    public static GiftNotices parseGiftNotices(Result r) {
        if (!r.ok()) return GiftNotices.EMPTY;
        JsonObject b = r.body();
        try {
            List<GiftJoin> joins = new ArrayList<>();
            if (b.has("joins") && b.get("joins").isJsonArray()) {
                for (JsonElement el : b.getAsJsonArray("joins")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject o = el.getAsJsonObject();
                    String id = str(o, "joinId");
                    if (!isGiftId(id) || !o.has("seq")) continue;
                    String name = LiveChatRules.clean(str(o, "name"), LiveChatRules.MAX_AUTHOR);
                    String reason = GiftJoin.CLOSE_CALL.equals(str(o, "reason")) ? GiftJoin.CLOSE_CALL : "";
                    int eta = o.has("etaMinutes") && o.get("etaMinutes").isJsonPrimitive()
                        ? Math.max(0, Math.min(60, o.get("etaMinutes").getAsInt())) : 0;
                    joins.add(new GiftJoin(o.get("seq").getAsLong(), id, str(o, "uuid"), name.isBlank() ? "Someone" : name,
                        reason, eta));
                }
            }
            List<GiftOffer> gifts = new ArrayList<>();
            if (b.has("gifts") && b.get("gifts").isJsonArray()) {
                for (JsonElement el : b.getAsJsonArray("gifts")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject o = el.getAsJsonObject();
                    String id = str(o, "giftId");
                    String target = str(o, "target");
                    if (!isGiftId(id) || target.isBlank() || !o.has("seq")) continue;
                    String from = LiveChatRules.clean(str(o, "from"), LiveChatRules.MAX_AUTHOR);
                    boolean all = o.has("all") && o.get("all").isJsonPrimitive() && o.get("all").getAsBoolean();
                    gifts.add(new GiftOffer(o.get("seq").getAsLong(), id, target, from.isBlank() ? "Someone" : from, all));
                }
            }
            return new GiftNotices(List.copyOf(joins), List.copyOf(gifts));
        } catch (RuntimeException e) {
            return GiftNotices.EMPTY;
        }
    }

    /**
     * This client joined the stream's chat through a TV. {@code eligible}: not Kid mode and Livestreaming
     * on — only then may the streamer be offered to gift it a Live Eye.
     */
    public static CompletableFuture<Result> chatJoin(String base, UUID uuid, String name, boolean eligible,
                                                     @Nullable String room) {
        JsonObject body = new JsonObject();
        withRoom(body, room);
        body.addProperty("uuid", uuid.toString());
        body.addProperty("name", name);
        body.addProperty("eligible", eligible);
        return post(base, "/live/chat/join", body);
    }

    /**
     * The server tells the relay {@code uuid} is about {@code etaMinutes} from a rare challenge; the streamer
     * on air then sees it as a close-call join and may gift them the Live Eye. Always 200 for a well-formed
     * call ({@code notified} says whether the streamer was told); 409 not_live; 404 from an older relay.
     */
    public static CompletableFuture<Result> closeCall(String base, UUID uuid, String name, int etaMinutes) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid.toString());
        body.addProperty("name", name);
        body.addProperty("etaMinutes", etaMinutes);
        return post(base, "/live/closecall", body);
    }

    /** The streamer (proved by its stream {@code token}) offers the viewer of {@code joinId} a Live Eye. */
    public static CompletableFuture<Result> gift(String base, String token, String joinId) {
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        body.addProperty("joinId", joinId);
        return post(base, "/live/gift", body);
    }

    /** A Minecraft player name: the only shape a viewer name may take before it reaches a button or command. */
    private static final java.util.regex.Pattern PLAYER_NAME = java.util.regex.Pattern.compile("[A-Za-z0-9_]{1,16}");

    /** The most viewer names {@link #parseGiftViewers} keeps. */
    public static final int MAX_GIFT_VIEWERS = 20;

    /**
     * The streamer ({@code token}) asks who is watching through a TV and could take the Live Eye
     * ({@code /liveeye gift}): 200 {@code {viewers:[{name}]}} → {@link #parseGiftViewers}; 403 not on air; 404 from
     * an older relay.
     */
    public static CompletableFuture<Result> giftViewers(String base, String token) {
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        return post(base, "/live/gift/viewers", body);
    }

    /**
     * The streamer ({@code token}) offers the TV viewer {@code name} a Live Eye ({@code /liveeye gift <name>}).
     * 200 {@code {name}}; 404 {@code not_watching}; 409 {@code already_offered}; 404 with no error from an
     * older relay. The viewer then sees the same offer as a prompted gift.
     */
    public static CompletableFuture<Result> giftOffer(String base, String token, String name) {
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        body.addProperty("name", name);
        return post(base, "/live/gift/offer", body);
    }

    /**
     * The streamer ({@code token}) offers the Live Eye to every TV viewer who could take it ({@code /liveeye gift all}):
     * the first to accept gets it. 200 {@code {count}}; 404 {@code not_watching}; 409 {@code already_offered} /
     * {@code already_given}.
     */
    public static CompletableFuture<Result> giftOfferAll(String base, String token) {
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        body.addProperty("all", true);
        return post(base, "/live/gift/offer", body);
    }

    /**
     * The holder sat idle ({@code LiveEyeAfkOffer}): the same offer to every viewer as {@link #giftOfferAll}, marked
     * {@code auto} so {@link #giftWithdraw} can take it back when they return. An older relay ignores the mark.
     */
    public static CompletableFuture<Result> giftOfferAway(String base, String token) {
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        body.addProperty("all", true);
        body.addProperty("auto", true);
        return post(base, "/live/gift/offer", body);
    }

    /**
     * The holder is back: take back this stream's unclaimed away offers ({@link #giftOfferAway}); hand-made and
     * accepted ones stand. 200 {@code {count}}; 403 not on air; 404 from an older relay.
     */
    public static CompletableFuture<Result> giftWithdraw(String base, String token) {
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        return post(base, "/live/gift/withdraw", body);
    }

    /** A {@link #giftViewers} reply's names, cleaned and capped; empty on any failure. */
    public static List<String> parseGiftViewers(Result r) {
        if (!r.ok() || !r.body().has("viewers") || !r.body().get("viewers").isJsonArray()) return List.of();
        try {
            List<String> names = new ArrayList<>();
            for (JsonElement el : r.body().getAsJsonArray("viewers")) {
                if (!el.isJsonObject()) continue;
                String name = LiveChatRules.clean(str(el.getAsJsonObject(), "name"), LiveChatRules.MAX_AUTHOR);
                if (PLAYER_NAME.matcher(name).matches() && !names.contains(name)) names.add(name);
                if (names.size() >= MAX_GIFT_VIEWERS) break;
            }
            return List.copyOf(names);
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /** The viewer's server redeems {@code giftId} for {@code uuid}: 200 once, only for the gift's viewer. */
    public static CompletableFuture<Result> giftClaim(String base, String giftId, UUID uuid) {
        JsonObject body = new JsonObject();
        body.addProperty("giftId", giftId);
        body.addProperty("uuid", uuid.toString());
        return post(base, "/live/gift/claim", body);
    }

    /** A chat poll's page; {@link ChatPage#EMPTY} on any failure (seq −1 keeps the cursor untouched). */
    public static ChatPage parseChat(Result r) {
        if (!r.ok()) return ChatPage.EMPTY;
        JsonObject b = r.body();
        try {
            boolean live = b.has("live") && b.get("live").getAsBoolean();
            long seq = b.has("seq") ? b.get("seq").getAsLong() : -1;
            List<ChatLine> lines = new ArrayList<>();
            if (b.has("messages") && b.get("messages").isJsonArray()) {
                for (JsonElement el : b.getAsJsonArray("messages")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject m = el.getAsJsonObject();
                    // Cleaned here, not trusted from the relay: no § codes, control chars or line breaks, capped.
                    String content = LiveChatRules.clean(m.has("content") && !m.get("content").isJsonNull() ? m.get("content").getAsString() : null,
                        LiveChatRules.MAX_CONTENT);
                    if (content.isBlank() || !m.has("seq")) continue;
                    String author = LiveChatRules.clean(m.has("author") && !m.get("author").isJsonNull() ? m.get("author").getAsString() : null,
                        LiveChatRules.MAX_AUTHOR);
                    String uuid = m.has("uuid") && !m.get("uuid").isJsonNull() ? m.get("uuid").getAsString() : null;
                    String sourceName = m.has("source") && m.get("source").isJsonPrimitive() ? m.get("source").getAsString() : null;
                    Source source = Source.parse(sourceName);
                    Via via = Via.parse(m.has("via") && !m.get("via").isJsonNull() ? m.get("via").getAsString() : null);
                    lines.add(new ChatLine(m.get("seq").getAsLong(), m.has("ts") ? m.get("ts").getAsLong() : 0L,
                        author.isBlank() ? "Someone" : author, uuid, content, source, parseLogRequest(m), via,
                        LiveTakeoverClient.parsePollLine(m), parseMoment(m), parseRestart(m), parseDeath(m), parseTr(m), parseChannel(m), parseSrc(m), sourceName, parseHonour(m), flag(m, "known"), parseLeft(m)));
                }
            }
            List<Long> deleted = new ArrayList<>();
            if (b.has("deleted") && b.get("deleted").isJsonArray()) {
                for (JsonElement el : b.getAsJsonArray("deleted")) {
                    if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) deleted.add(el.getAsLong());
                }
            }
            return new ChatPage(live, seq, List.copyOf(lines), List.copyOf(deleted), parseReactions(b), parseTranslations(b), parseTranslatedBy(b));
        } catch (RuntimeException e) {
            return ChatPage.EMPTY;
        }
    }

    /** {@code reason} (nullable) says why — died, removed, left, … — for the #live-eye "has gone offline" post. */
    public static CompletableFuture<Result> stop(String token, @Nullable String reason) {
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        if (reason != null && !reason.isEmpty()) body.addProperty("reason", reason);
        return post("/live/stop", body);
    }

    // ---- death takeover --------------------------------------------------------------------------

    /**
     * The streamer died this moment: from now their stream protects nothing, so anyone putting a Live
     * Eye on takes the channel at once. The offer to viewers ({@link #died}) still waits for them to
     * have seen the death. An older relay answers 404, which changes nothing.
     */
    public static CompletableFuture<Result> markDied(String token, @Nullable StreamerDeath death) {
        return post("/live/died/mark", markDiedBody(token, death));
    }

    /**
     * How the streamer died, for the chat line the relay tells once viewers have seen it: {@code text} vanilla's death
     * message in English, {@code message} the same as component JSON, {@code life} the one that ended, for the flowers'
     * one-life board.
     */
    public record StreamerDeath(String text, @Nullable JsonObject message, @Nullable Life life) {}

    static JsonObject markDiedBody(String token, @Nullable StreamerDeath death) {
        JsonObject body = withLife(new JsonObject(), death == null ? null : death.life());
        body.addProperty("token", token);
        if (death == null) return body;
        body.addProperty("text", death.text());
        if (death.message() != null) body.add("message", death.message());
        return body;
    }

    /**
     * The streamer died (they may stream on through the death screens): the relay offers the stream
     * to every in-game viewer, and the first to accept takes it over.
     */
    public static CompletableFuture<Result> died(String token) {
        JsonObject body = new JsonObject();
        body.addProperty("token", token);
        return post("/live/died", body);
    }

    /** Why a stream is on offer: its streamer died, or took the Live Eye off. */
    public static final String TAKEOVER_REMOVED = "removed";

    /**
     * A stream on offer: {@code id} to accept it, {@code from} whose it was, open {@code untilMs} more;
     * {@code removed} when they took the Live Eye off rather than died.
     */
    public record Takeover(String id, String from, long untilMs, boolean removed) {
        public Takeover(String id, String from, long untilMs) {
            this(id, from, untilMs, false);
        }
    }

    /** The {@code takeover} offer in a status body, or null (none, or from an older relay). */
    @Nullable
    public static Takeover parseTakeover(Result r) {
        if (!r.ok() || !r.body().has("takeover") || !r.body().get("takeover").isJsonObject()) return null;
        JsonObject t = r.body().getAsJsonObject("takeover");
        String id = str(t, "id");
        if (!id.matches("[0-9a-f]{8,64}")) return null;
        long until;
        try {
            until = t.has("untilMs") ? t.get("untilMs").getAsLong() : 0L;
        } catch (RuntimeException e) {
            return null;
        }
        if (until <= 0) return null;
        return new Takeover(id, LiveChatRules.clean(str(t, "from"), 32), until, TAKEOVER_REMOVED.equals(str(t, "reason")));
    }

    /** First to accept wins: 200 {@code {ticket}}; 409 {@code taken} / {@code gone} for everyone after. */
    public static CompletableFuture<Result> acceptTakeover(Channel channel, String id, UUID uuid, String name) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        body.addProperty("uuid", uuid.toString());
        body.addProperty("name", name);
        return post(viewerBase(channel), "/live/takeover/accept", body);
    }

    /** The winner's game server, before it swaps their TV for a Live Eye: is {@code ticket} theirs and unspent? */
    public static CompletableFuture<Boolean> verifyTakeover(String ticket, UUID uuid) {
        if (!ticket.matches("[0-9a-f]{16,128}")) return CompletableFuture.completedFuture(false);
        HttpRequest req = HttpRequest.newBuilder(URI.create(base() + "/live/takeover/verify?ticket=" + ticket + "&uuid=" + uuid))
            .timeout(RELAY_TIMEOUT).header("Accept", "application/json").GET().build();
        return send(RELAY, req, true).handle((r, t) -> r != null && r.ok()
            && r.body().has("valid") && r.body().get("valid").getAsBoolean());
    }

    /** Which Live Feed channel a viewer watches: the public one, or the dev one Free Play TVs show. */
    public enum Channel { LIVE, DEV }

    /**
     * Everyone watches the public feed, except a Free Play run while a dev is streaming: then its TVs
     * show the dev channel. On every build.
     */
    public static Channel viewerChannel(boolean freePlay, boolean devLive) {
        return freePlay && devLive ? Channel.DEV : Channel.LIVE;
    }

    /** The relay base a viewer of {@code channel} reads from. */
    public static String viewerBase(Channel channel) {
        return channel == Channel.DEV ? DungeonTrain.devRelayBaseUrl() : DungeonTrain.liveRelayBaseUrl();
    }

    public static CompletableFuture<Result> status(@Nullable UUID viewer, Channel channel) {
        return status(viewer, channel, null);
    }

    /**
     * The life a stream or a watch happened in, for the relay's one-life Live Feed boards. A blank
     * {@code lifeId} (a server that never said) earns the all-time boards only.
     */
    public record Life(String lifeId, boolean freePlay, String version) {
        public Life {
            lifeId = lifeId == null ? "" : lifeId;
            version = version == null ? "" : version;
        }
    }

    /**
     * {@link #status(UUID, Channel)}, and with a non-null {@code ranked} the viewer's watching counts
     * toward the relay's "Longest Viewer" boards — all-time, and one-life for {@code ranked}'s life.
     * Pass it only with the player's consent.
     */
    public static CompletableFuture<Result> status(@Nullable UUID viewer, Channel channel, @Nullable Life ranked) {
        return status(viewer, channel, ranked, null);
    }

    /**
     * As above; a ranked poll also carries {@code name}, the viewer's own player name, which shows on
     * the streamer's "the crowd" death page among this life's longest watchers.
     */
    public static CompletableFuture<Result> status(@Nullable UUID viewer, Channel channel, @Nullable Life ranked,
                                                   @Nullable String name) {
        return status(viewer, channel, ranked, name, false);
    }

    /** As above; {@code headTv}: the viewer wears a TV, so a named poll lists them on the Live page. */
    public static CompletableFuture<Result> status(@Nullable UUID viewer, Channel channel, @Nullable Life ranked,
                                                   @Nullable String name, boolean headTv) {
        return status(viewer, channel, ranked, name, headTv, false);
    }

    /** As above; {@code secondSlot}: a TV here shows the second stream too, so the viewer counts on that slot as well. */
    public static CompletableFuture<Result> status(@Nullable UUID viewer, Channel channel, @Nullable Life ranked,
                                                   @Nullable String name, boolean headTv, boolean secondSlot) {
        String path = withRemovedOffer(statusPath(viewer, ranked, name, headTv, secondSlot));
        HttpRequest req = HttpRequest.newBuilder(URI.create(viewerBase(channel) + path))
            .timeout(RELAY_TIMEOUT).header("Accept", "application/json").GET().build();
        return send(RELAY, req, true);
    }

    /**
     * The status request's path: {@code ?viewer=} names who is watching, {@code &lb=1} lets it rank,
     * and {@code life}/{@code fp}/{@code v} say which life it ranks in.
     */
    static String statusPath(@Nullable UUID viewer, @Nullable Life ranked) {
        return statusPath(viewer, ranked, null);
    }

    /** {@link #statusPath(UUID, Life)}, plus {@code &name=} on a ranked poll (consent already given). */
    static String statusPath(@Nullable UUID viewer, @Nullable Life ranked, @Nullable String name) {
        return statusPath(viewer, ranked, name, false);
    }

    /**
     * {@link #statusPath(UUID, Life, String)}, plus {@code &head=1} on a named poll from a viewer
     * wearing a TV: the public Live page lists their name among the TV wearers.
     */
    static String statusPath(@Nullable UUID viewer, @Nullable Life ranked, @Nullable String name, boolean headTv) {
        return statusPath(viewer, ranked, name, headTv, false);
    }

    /**
     * {@link #statusPath(UUID, Life, String, boolean)}, plus {@code &slot=second} when a TV in this
     * world shows the second stream (Two Streams): the relay counts the viewer on that slot too. Only
     * with a viewer id, since an anonymous poll counts nowhere.
     */
    static String statusPath(@Nullable UUID viewer, @Nullable Life ranked, @Nullable String name, boolean headTv, boolean secondSlot) {
        String path = statusPathBase(viewer, ranked);
        if (viewer != null && secondSlot) path += "&slot=" + CHANNEL_SECOND;
        if (viewer == null || ranked == null || name == null || name.isBlank()) return path;
        path += "&name=" + java.net.URLEncoder.encode(name, java.nio.charset.StandardCharsets.UTF_8);
        return headTv ? path + "&head=1" : path;
    }

    /**
     * {@code removedOffer=1}: this mod can word a takeover offer whose streamer took the Live Eye off
     * ({@link Takeover#removed}), so the relay offers those too; older mods only ever hear of deaths.
     */
    static String withRemovedOffer(String path) {
        return path + (path.indexOf('?') < 0 ? "?" : "&") + "removedOffer=1";
    }

    private static String statusPathBase(@Nullable UUID viewer, @Nullable Life ranked) {
        if (viewer == null) return "/live/status";
        String path = "/live/status?viewer=" + viewer;
        if (ranked == null) return path;
        path += "&lb=1";
        if (ranked.lifeId().isEmpty()) return path;
        return path + "&life=" + ranked.lifeId() + "&fp=" + (ranked.freePlay() ? 1 : 0)
            + "&v=" + java.net.URLEncoder.encode(ranked.version(), java.nio.charset.StandardCharsets.UTF_8);
    }

    public static Status parseStatus(Result r) {
        if (!r.ok()) return Status.OFFLINE;
        // The relay's routes around Cloudflare ride every status (LiveRoutes); none listed turns them off.
        LiveRoutes.noteReply(r, DungeonTrain.isDevBuild());
        return parseStatus(r, r.body(), true);
    }

    /**
     * One status object; {@code withSecond} reads its {@code second} block too (one level: the second
     * stream's own body never carries one). Shared viewer figures ({@code viewers}, {@code cap}, {@code slot})
     * are read from whichever object they are on; the relay puts them on the outer body.
     */
    private static Status parseStatus(Result r, JsonObject b, boolean withSecond) {
        boolean live = b.has("live") && b.get("live").getAsBoolean();
        int viewers = b.has("viewers") ? b.get("viewers").getAsInt() : 0;
        int cap = b.has("cap") ? b.get("cap").getAsInt() : 0;
        boolean slot = !b.has("slot") || b.get("slot").getAsBoolean();
        // Relay-supplied URLs a viewer's ffmpeg will fetch: https (or loopback http) to an HLS playlist
        // or a .ts segment, or nothing. A live status with no usable playlist reads as off air.
        String replayUrl = LiveUrls.orNull(str(b, "replayUrl"), ".ts");
        String playlistUrl = LiveUrls.orNull(str(b, "playlistUrl"), ".m3u8");
        if (live && playlistUrl == null) {
            LOGGER.debug("[DungeonTrain] live status: refusing playlistUrl {}", str(b, "playlistUrl"));
            live = false;
        }
        if (!live) return new Status(false, null, null, null, viewers, cap, slot, replayUrl, false, List.of());
        // Ended: the streamer stopped and the relay keeps the stream on air while viewers play out its
        // tail; replayUrl is where a TV goes once it has reached the end.
        boolean ended = b.has("ended") && b.get("ended").getAsBoolean();
        Twitch tw = parseTwitch(b);
        Status second = withSecond ? parseSecond(r, b, viewers, cap, slot) : null;
        return new Status(true, str(b, "session"), playlistUrl, str(b, "streamer"), viewers, cap, slot,
            ended ? replayUrl : null, ended, parseVariants(b, playlistUrl), tw == null ? null : tw.login(), second,
            slotName(str(b, "channel")), parseMic(b));
    }

    /**
     * A streamer's microphone, as a status describes it: {@code enabled} = the stream carries a mic track
     * (track 0 is the game with the mic, track 1 the game alone), {@code on} = the mic is open now,
     * {@code kids} = the relay has approved this streamer's voice for Kid mode listeners (a relay that
     * says nothing has not: Kid mode then plays the game alone, {@link LiveSoundTrack}).
     */
    public record Mic(boolean enabled, boolean on, boolean kids) {
        public Mic(boolean enabled, boolean on) {
            this(enabled, on, false);
        }
    }

    /** The status body's {@code mic} block, or null when it has none (an older relay) or it is malformed. */
    @Nullable
    static Mic parseMic(JsonObject b) {
        if (!b.has("mic") || !b.get("mic").isJsonObject()) return null;
        JsonObject m = b.getAsJsonObject("mic");
        return new Mic(bool(m, "enabled"), bool(m, "on"), bool(m, "kids"));
    }

    private static boolean bool(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() && e.getAsBoolean();
    }

    /** A relay slot name from a status body: {@code main} or {@code second}, anything else null. */
    @Nullable
    static String slotName(@Nullable String channel) {
        return CHANNEL_MAIN.equals(channel) || CHANNEL_SECOND.equals(channel) ? channel : null;
    }

    /**
     * The chat room of one stream of a pair: its own {@link Status#channel}, else the slot it usually
     * sits on ({@code second} for the status's second block, {@code main} for the primary).
     */
    public static String roomOf(@Nullable Status stream, boolean isSecond) {
        String c = stream == null ? null : stream.channel();
        return c != null ? c : isSecond ? CHANNEL_SECOND : CHANNEL_MAIN;
    }

    /** The {@code second} block of a live status: a live status of its own, or null when absent, malformed or dark. */
    @Nullable
    static Status parseSecond(Result r, JsonObject outer, int viewers, int cap, boolean slot) {
        if (!outer.has("second") || !outer.get("second").isJsonObject()) return null;
        JsonObject s = outer.getAsJsonObject("second");
        try {
            Status parsed = parseStatus(r, s, false);
            if (!parsed.live()) return null;
            // The viewer figures are the outer body's (one room per poll): carry them so a TV on the
            // second stream reads the same cap and slot answer.
            return new Status(true, parsed.session(), parsed.playlistUrl(), parsed.streamer(), viewers, cap, slot,
                parsed.replayUrl(), parsed.ended(), parsed.variants(), parsed.twitchLogin(), null, parsed.channel(), parsed.mic());
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] live status: ignoring malformed second block", e);
            return null;
        }
    }


    /** PUT a local file to a signed URL with exactly the signed headers. */
    public static CompletableFuture<Result> upload(SignedPut target, Path file) {
        return withTransportRetry(client -> put(client, target, () -> HttpRequest.BodyPublishers.ofFile(file)), UPLOAD_RETRIES);
    }

    /** PUT {@code body} (UTF-8) to a signed URL with exactly the signed headers — a rewritten playlist. */
    public static CompletableFuture<Result> upload(SignedPut target, String body) {
        return withTransportRetry(client -> put(client, target, () -> HttpRequest.BodyPublishers.ofString(body)), UPLOAD_RETRIES);
    }

    /** A request body that may fail to open (a file the encoder already deleted). */
    private interface Body {
        HttpRequest.BodyPublisher open() throws Exception;
    }

    private static CompletableFuture<Result> put(HttpClient client, SignedPut target, Body body) {
        // Only an https PUT target (or loopback http, a local relay's stand-in bucket).
        if (!LiveUrls.allowed(target.url(), "")) {
            return CompletableFuture.completedFuture(new Result(0, null,
                new IllegalArgumentException("refusing a non-https upload target")));
        }
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(target.url()))
                .timeout(UPLOAD_TIMEOUT)
                .PUT(body.open());
            target.headers().forEach(b::header);
            CompletableFuture<HttpResponse<String>> sent = client.sendAsync(b.build(), HttpResponse.BodyHandlers.ofString());
            CompletableFuture<Result> out = sent
                .thenApply(resp -> new Result(resp.statusCode(), null, null))
                .exceptionally(t -> new Result(0, null, t));
            cancelWith(out, sent);
            return out;
        } catch (Throwable t) {
            return CompletableFuture.completedFuture(new Result(0, null, t));
        }
    }

    /** Cancelling {@code out} also cancels {@code work}: cancelling a stage never reaches what feeds it. */
    private static void cancelWith(CompletableFuture<?> out, CompletableFuture<?> work) {
        out.whenComplete((r, t) -> {
            if (out.isCancelled()) work.cancel(true);
        });
    }

    /**
     * Run {@code attempt} on the shared storage client; on a transport failure (a pooled keep-alive
     * socket the far end already closed — "header parser received no bytes" — or a timeout) run it
     * again straight away, up to {@code retries} more times, each on a fresh client so it cannot pick
     * up another stale socket. A signed PUT is idempotent. An HTTP status (4xx/5xx) is never retried:
     * a bad payload stays bad. Nor is a connection that never opened: the socket was not stale, and the
     * caller has other routes to try.
     *
     * <p>Cancelling the returned future stops the running attempt and any more: an upload nobody waits for
     * would otherwise go on filling the link the next one needs.</p>
     *
     * <p>Not {@code jdk.httpclient.keepalive.timeout}: the JDK reads it once per JVM, when the first
     * HttpClient anywhere is built, and it would change every client.</p>
     */
    static CompletableFuture<Result> withTransportRetry(java.util.function.Function<HttpClient, CompletableFuture<Result>> attempt, int retries) {
        return withTransportRetry(attempt, retries, STORAGE, LiveFeedClient::freshStorageClient);
    }

    /** As above, with the clients supplied (tests pass null clients and a counting attempt). */
    static CompletableFuture<Result> withTransportRetry(java.util.function.Function<HttpClient, CompletableFuture<Result>> attempt, int retries,
                                                       HttpClient first, java.util.function.Supplier<HttpClient> fresh) {
        CompletableFuture<Result> out = new CompletableFuture<>();
        CompletableFuture<Result> sending = attempt.apply(first);
        cancelWith(out, sending);
        sending.whenComplete((r, error) -> {
            if (out.isDone()) return;
            if (error != null) {
                out.completeExceptionally(error);
                return;
            }
            if (retries <= 0 || !isTransportFailure(r) || neverConnected(r)) {
                out.complete(r);
                return;
            }
            LOGGER.debug("[DungeonTrain] live upload transport failure, retrying on a fresh connection: {}", String.valueOf(r.error()));
            HttpClient client = fresh.get();
            CompletableFuture<Result> again = withTransportRetry(attempt, retries - 1, client, fresh);
            cancelWith(out, again);
            again.whenComplete((ok, t) -> {
                if (client != null) client.shutdown();
                if (t != null) out.completeExceptionally(t);
                else out.complete(ok);
            });
        });
        return out;
    }

    private static boolean neverConnected(Result r) {
        for (Throwable t = r.error(); t != null; t = t.getCause()) {
            if (t instanceof java.net.http.HttpConnectTimeoutException) return true;
        }
        return false;
    }

    /** Status 0 from an I/O error or a timeout — the network, not the server, said no. */
    static boolean isTransportFailure(Result r) {
        if (r.status() != 0 || r.error() == null) return false;
        Throwable t = r.error();
        while ((t instanceof java.util.concurrent.CompletionException || t instanceof java.util.concurrent.ExecutionException) && t.getCause() != null) {
            t = t.getCause();
        }
        // HttpTimeoutException is an IOException; a missing local file is too, but retrying cannot help it.
        return t instanceof java.io.IOException
            && !(t instanceof java.io.FileNotFoundException || t instanceof java.nio.file.NoSuchFileException);
    }

    private static HttpClient freshStorageClient() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    static CompletableFuture<Result> post(String path, JsonObject body) {
        return post(base(), path, body);
    }

    /** GET {@code path} on the streamer's relay. */
    static CompletableFuture<Result> get(String path) {
        return getUrl(RELAY, base() + path);
    }

    private static CompletableFuture<Result> post(String base, String path, JsonObject body) {
        return post(RELAY, base, path, body);
    }

    /** POST {@code body} to {@code base + path} on {@code relay}; resent on a dead socket only if {@link #RESENDABLE_POSTS} names it. */
    static CompletableFuture<Result> post(RelayConnection relay, String base, String path, JsonObject body) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + path))
            .timeout(RELAY_TIMEOUT)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build();
        return send(relay, req, RESENDABLE_POSTS.contains(path));
    }

    /** GET {@code url} on {@code relay}; a read, so resent on a dead socket. */
    static CompletableFuture<Result> getUrl(RelayConnection relay, String url) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
            .timeout(RELAY_TIMEOUT).header("Accept", "application/json").GET().build();
        return send(relay, req, true);
    }

    /**
     * Send {@code req} to the relay. {@code resendable}: safe to repeat, so the shared client is used and a
     * dead socket is retried on a fresh one; otherwise it is sent once, on a fresh connection of its own.
     */
    private static CompletableFuture<Result> send(RelayConnection relay, HttpRequest req, boolean resendable) {
        try {
            return (resendable ? relay.sendAsync(req, true) : relay.sendOnceFresh(req))
                .thenApply(resp -> new Result(resp.statusCode(), parse(resp.body()), null))
                .exceptionally(t -> {
                    LOGGER.debug("[DungeonTrain] live relay call failed: {}", t.toString());
                    return new Result(0, null, t);
                });
        } catch (Throwable t) {
            return CompletableFuture.completedFuture(new Result(0, null, t));
        }
    }

    @Nullable
    private static JsonObject parse(String body) {
        if (body == null || body.isBlank()) return null;
        try {
            JsonElement el = JsonParser.parseString(body);
            return el.isJsonObject() ? el.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
