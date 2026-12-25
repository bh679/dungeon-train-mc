package games.brennan.dungeontrain.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.event.MultiplayerState;
import games.brennan.dungeontrain.net.relay.RelayOutbox;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * POSTs a compact "world info" telemetry record to the Dungeon Train relay on every player join, so the
 * private data explorer's <b>Mods</b> and <b>Seeds</b> cards (dp-relay ≥ 0.17.0) can populate for that
 * game. The record carries enough to identify and reproduce a run:
 * <ul>
 *   <li>the world seed ({@code ServerLevel#getSeed}) and the train generation seed plus its regen inputs
 *       (mode, group size, carriage dims, train Y, starting dimension),</li>
 *   <li>the Dungeon Train version + launcher, and</li>
 *   <li>the full installed-mods list as structured {@code {modId, version}} objects, and</li>
 *   <li>the data packs added on top ({@link DataPackReport}), with whether the player was already in
 *       Free Play, so we can see how many players use packs before deciding what they should mean.</li>
 * </ul>
 *
 * <p>Unlike {@link WorldJoinReport} — which formats the same facts as a truncated, spoiler-collapsed
 * Discord string and fires <b>once per world</b> — this reports the complete structured data on
 * <b>every join</b> (no one-shot flag), so each session is attributed. The relay dedupes a record that
 * matches the player's previous one (same seeds + version + mod set), so posting per join is cheap.</p>
 *
 * <p>Invoked from the same {@code joinMessageSuffix} seam as {@link WorldJoinReport} in
 * {@code DungeonTrain}: server thread, already gated by Discord Presence's Discord-enabled +
 * network-consent path. The whole thing is wrapped no-throw and the record is handed to the durable
 * {@link RelayOutbox} (persisted, delivered at-least-once on the next flush — mirroring
 * {@code EchoUsageReporter}), so a failed or slow report can never disrupt the join or cost a tick.</p>
 *
 * <p>The report waits for the client's content mode ({@link PendingWorldInfo}): it goes out when that
 * arrives, after ten seconds without it, or when the player leaves, whichever is first. A mode changed
 * mid-world reports again.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class WorldInfoReporter {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final PendingWorldInfo PENDING = new PendingWorldInfo();

    /**
     * A single installed mod as reported to the relay: its id and version string, plus — when the
     * {@code dtmodverify} engine's scan has finished ({@link games.brennan.dungeontrain.compat.DtModVerifyBridge}) — the file it came
     * from: {@code sha1}, {@code size} and {@code fileName}. The relay keeps those so the Approved
     * Mods page can show which files ship under which ids (hash-verified whitelist). Null when
     * unknown; they are then simply omitted from the payload.
     */
    record ModEntry(String modId, String version, String sha1, Long size, String fileName, String carrierSha1) {
        ModEntry(String modId, String version) {
            this(modId, version, null, null, null, null);
        }

        ModEntry(String modId, String version, String sha1, Long size, String fileName) {
            this(modId, version, sha1, size, fileName, null);
        }
    }

    private WorldInfoReporter() {}

    /**
     * A player joined: report them now if their client's content mode is known, else hold the report
     * until it is. No-op when disabled, when the server/player can't be resolved, or on any error.
     * Called on the server thread while Discord Presence assembles the join message.
     */
    /** Join reports built before the player's internet answer was known, by player. */
    private static final java.util.Map<UUID, String> AWAITING_CONSENT = new java.util.concurrent.ConcurrentHashMap<>();

    public static void report(UUID playerId, String playerName) {
        try {
            if (!DungeonTrainConfig.isWorldInfoToRelay()) {
                return;
            }
            var server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return;
            }
            // Confirm the join is a live server player (mirrors WorldJoinReport).
            var player = server.getPlayerList().getPlayer(playerId);
            if (player == null) {
                return;
            }

            // At the join itself, not when the held report goes out: others read the flag.
            MultiplayerState.observeJoin(server, player);
            if (PENDING.joined(playerId, playerName, ContentModeMirror.isKnown(playerId), server.getTickCount())) {
                send(server, player, playerName);
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] world-info relay report failed: {}", t.toString());
        }
    }

    /** The client said its content mode; {@code changed} when that differs from what the server assumed. */
    public static void onContentMode(ServerPlayer player, boolean changed) {
        String name = PENDING.modeArrived(player.getUUID(), changed);
        if (name != null) send(player.server, player, name);
    }

    /** The client's internet answer arrived as yes: send the join report that was waiting on it. */
    public static void onConsent(ServerPlayer player) {
        String name = AWAITING_CONSENT.remove(player.getUUID());
        if (name != null) send(player.server, player, name);
    }

    /** The player is leaving: send a report still waiting. Call before their content mode is forgotten. */
    public static void onLeave(ServerPlayer player) {
        String name = PENDING.left(player.getUUID());
        if (name != null) send(player.server, player, name);
        // Whatever still waits on an answer that never came goes with them.
        AWAITING_CONSENT.remove(player.getUUID());
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        PENDING.expired(server.getTickCount()).forEach((id, name) -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) send(server, player, name);
        });
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PENDING.clear();
        AWAITING_CONSENT.clear();
    }

    /** Build and queue the record as things stand now. No-throw. */
    private static void send(MinecraftServer server, ServerPlayer player, String playerName) {
        try {
            // The join comes before the client's internet answer: held until the consent sync says yes.
            if (!games.brennan.dungeontrain.event.UploadConsent.allowed(player)) {
                AWAITING_CONSENT.put(player.getUUID(), playerName);
                return;
            }
            AWAITING_CONSENT.remove(player.getUUID());
            var overworld = server.overworld();
            DungeonTrainWorldData data = DungeonTrainWorldData.get(overworld);
            var cfg = data.getGenerationConfig();
            var dims = data.dims();

            String uuid = player.getUUID().toString().replace("-", "");
            JsonObject payload = buildPayload(
                    uuid,
                    playerName,
                    overworld.getSeed(),
                    cfg.seed(),
                    cfg.mode().name(),
                    cfg.groupSize(),
                    dims.length(), dims.width(), dims.height(),
                    data.getTrainY(),
                    data.startingDimension().name(),
                    WorldJoinReport.modVersion(),
                    LauncherInfo.describe(server.isDedicatedServer()),
                    installedMods(),
                    clientLanguage(player),
                    // Sticky for this server run, so the LAN host is reported multiplayer alongside
                    // the guest whose join flipped it — see MultiplayerState.
                    MultiplayerState.isMultiplayer(server),
                    // The player's own content tier, from the per-player mirror their client syncs on
                    // login. Per-player rather than host-scoped: on a shared server this
                    // records what THIS session was actually served.
                    ContentModeMirror.get(player).name().toLowerCase(java.util.Locale.ROOT),
                    DataPackReport.collect(server),
                    RunIntegrity.isCheated(player));
            post(uuid, payload.toString());
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] world-info relay report failed: {}", t.toString());
        }
    }

    /**
     * Pure assembly of the world-info JSON payload — package-private so the shape can be unit-tested
     * without a running server. {@code worldSeed}/{@code trainSeed} are emitted as JSON <b>strings</b>:
     * they are 64-bit longs and JSON numbers would lose precision when the relay parses them in
     * JavaScript. {@code dims} is a nested {@code {l,w,h}} object; {@code mods} is an array of
     * {@code {modId,version}} objects (the caller sorts them for a stable relay-dedupe order).
     * {@code multiplayer} says whether this join happened on a multiplayer server run (see
     * {@link MultiplayerState}); the relay folds it into the explorer's play-mode stat, and it is
     * part of the record's dedupe identity there, so a solo→multiplayer flip stores a new record.
     *
     * <p>{@code contentMode} ("adult"/"kid") is the tier this session ran under, and is likewise part of
     * the relay's dedupe identity — switching mode mid-run stores a new record rather than deduping the
     * change away, which is the only evidence the switch happened.</p>
     *
     * <p>{@code dataPacks} is left out when null (they could not be read): the relay takes a missing
     * list as "didn't say" and an empty one as "has none".</p>
     */
    static JsonObject buildPayload(String uuid, String player, long worldSeed, long trainSeed,
                                   String mode, int groupSize, int length, int width, int height,
                                   int trainY, String startingDimension, String dtVersion,
                                   String launcher, List<ModEntry> mods, String language,
                                   boolean multiplayer,
                                   String contentMode,
                                   List<DataPackReport.PackEntry> dataPacks,
                                   boolean freePlay) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        body.addProperty("player", player);
        // Seeds as strings — 64-bit longs; JSON numbers lose precision on the relay's JS parse.
        body.addProperty("worldSeed", Long.toString(worldSeed));
        body.addProperty("trainSeed", Long.toString(trainSeed));
        body.addProperty("mode", mode);
        body.addProperty("groupSize", groupSize);
        JsonObject d = new JsonObject();
        d.addProperty("l", length);
        d.addProperty("w", width);
        d.addProperty("h", height);
        body.add("dims", d);
        body.addProperty("trainY", trainY);
        body.addProperty("startingDimension", startingDimension);
        body.addProperty("dtVersion", dtVersion);
        body.addProperty("launcher", launcher);
        body.addProperty("multiplayer", multiplayer);
        if (contentMode != null && !contentMode.isEmpty()) body.addProperty("contentMode", contentMode);
        JsonArray modsArr = new JsonArray();
        for (ModEntry m : mods) {
            JsonObject mo = new JsonObject();
            mo.addProperty("modId", m.modId());
            mo.addProperty("version", m.version());
            if (m.sha1() != null) mo.addProperty("sha1", m.sha1());
            if (m.size() != null) mo.addProperty("size", m.size());
            if (m.fileName() != null) mo.addProperty("fileName", m.fileName());
            // The mods/ jar that generated this file, when the engine found one: lets the relay's
            // server-side taint judge a launcher-generated file by its carrier.
            if (m.carrierSha1() != null) mo.addProperty("carrierSha1", m.carrierSha1());
            modsArr.add(mo);
        }
        body.add("mods", modsArr);
        if (dataPacks != null) body.add("dataPacks", packsJson(dataPacks));
        body.addProperty("freePlay", freePlay);
        // Emitted only when known — the relay coerces a missing value to "" anyway.
        if (language != null && !language.isEmpty()) {
            body.addProperty("language", language);
        }
        return body;
    }

    private static JsonArray packsJson(List<DataPackReport.PackEntry> packs) {
        JsonArray out = new JsonArray();
        for (DataPackReport.PackEntry p : packs) {
            JsonObject po = new JsonObject();
            po.addProperty("id", p.id());
            po.addProperty("added", p.added());
            if (p.details() != null) {
                if (p.details().sha1() != null) po.addProperty("sha1", p.details().sha1());
                JsonArray kinds = new JsonArray();
                p.details().kinds().forEach(kinds::add);
                po.add("kinds", kinds);
            }
            out.add(po);
        }
        return out;
    }

    /**
     * The player's Minecraft client locale (e.g. {@code en_us}), read from the vanilla-synced
     * {@code ClientInformation}. Returns {@code ""} when unavailable — never throws. Public so other
     * server-side upload paths (e.g. {@code SharedBookReporter}, {@code LetterReporter}) can stamp the
     * same client-locale value without re-deriving it.
     */
    public static String clientLanguage(net.minecraft.server.level.ServerPlayer player) {
        try {
            var info = player.clientInformation();
            String lang = info == null ? null : info.language();
            return lang == null ? "" : lang;
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * All installed mods as structured {@code {modId, version}} entries, sorted by modId. The sort gives
     * a stable order so the relay — which dedupes a record against the player's previous one by comparing
     * the mod array index-by-index — collapses every unchanged join to a single stored record. Distinct
     * from {@link WorldJoinReport}'s installed-mods list, which returns truncated {@code "modid vX"}
     * display strings for the Discord spoiler.
     */
    static List<ModEntry> installedMods() {
        List<ModEntry> out = new ArrayList<>();
        for (var info : ModList.get().getMods()) {
            // Non-blocking: the scan has long finished by the time a player joins a world; if it
            // has not, this record simply carries no file facts and the next one will.
            var file = games.brennan.dungeontrain.compat.DtModVerifyBridge.fileOf(info.getModId());
            out.add(file == null
                ? new ModEntry(info.getModId(), info.getVersion().toString())
                : new ModEntry(info.getModId(), info.getVersion().toString(), file.sha1(), file.size(), file.fileName(),
                    file.carrierSha1()));
        }
        out.sort(Comparator.comparing(ModEntry::modId));
        return out;
    }

    private static void post(String uuid, String json) {
        RelayOutbox.get().enqueue("/telemetry/world-info", json);
        LOGGER.debug("[DungeonTrain] world-info report for {} queued to the relay outbox.", uuid);
    }
}
