package games.brennan.dungeontrain.vault;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.chest.ChestGuard;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.data.InstallTag;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.market.MarketService;
import games.brennan.dungeontrain.net.relay.VaultOpenClient;
import games.brennan.dungeontrain.player.DifficultyPartition;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.portal.tribute.TributeRoomKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tells the relay which computer a player's vault is on, and lets it number the copies it already gets
 * (dp-relay {@code player-vault.js}). A vault is one difficulty's Ender Chest, Dungeon Chest, Tribute Chest and
 * room, and perk spending.
 *
 * <p><b>Watching only.</b> The relay counts how often it would have replaced or refused this computer's copy;
 * nothing it answers is put into the game, and no chest is read or written here. Two things are sent:</p>
 * <ul>
 *   <li>a {@code vault} field on each player backup ({@link #field}): this computer's {@link InstallTag}, which of
 *       the backup's chests belong to the difficulty being played, the number the relay last gave this computer
 *       ({@link VaultState}), the world's market counter, and whether the player is leaving;</li>
 *   <li>one call {@value #SETTLE_TICKS} ticks into a session ({@link VaultOpenClient}), so the relay knows the
 *       vault is in use here.</li>
 * </ul>
 *
 * <p>Only for a ranked run on the player's own game: never Free Play, a test world, or a dedicated server,
 * which holds no player's account and so cannot prove whose vault it is.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class VaultWatch {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** 30 seconds in-world, as {@code ProgressFollow} waits: consent has synced by then. */
    static final int SETTLE_TICKS = 20 * 30;
    private static final int CHECK_INTERVAL_TICKS = 20;
    static final String FIELD = "vault";
    private static final int SCHEMA = 1;

    /** Players who have logged in and not been opened yet. Server thread only. */
    private static final Set<UUID> WAITING = new HashSet<>();
    private static int tick = 0;
    /** File reads and the open call (a proof can take seconds): never the server thread. */
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "DungeonTrain-VaultWatch");
        t.setDaemon(true);
        return t;
    });

    /** Which of a backup's chests are one vault's. */
    record Keys(String ender, String profile, String room, String perks) {}

    private VaultWatch() {}

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !FMLEnvironment.dist.isClient()) return;
        UUID uuid = player.getUUID();
        WAITING.add(uuid);
        WORKER.execute(() -> VaultState.load(uuid)); // before the first backup wants the number
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        WAITING.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        WAITING.clear();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        tick++;
        if (tick % CHECK_INTERVAL_TICKS != 0 || WAITING.isEmpty()) return;
        MinecraftServer server = event.getServer();
        Iterator<UUID> it = WAITING.iterator();
        while (it.hasNext()) {
            ServerPlayer player = server.getPlayerList().getPlayer(it.next());
            if (player == null) {
                it.remove();
                continue;
            }
            if (!player.isAlive() || player.tickCount < SETTLE_TICKS) continue;
            it.remove();
            open(player);
        }
    }

    private static void open(ServerPlayer player) {
        if (!DungeonTrainConfig.isWorldInfoToRelay() || !NetworkConsentMirror.isGranted(player)) return;
        String difficulty = difficultyOf(player, EnderChestLockBridge.effectiveSlotKey(player));
        Optional<String> tag = difficulty == null ? Optional.empty() : InstallTag.get();
        if (tag.isEmpty()) return;
        UUID uuid = player.getUUID();
        Long base = VaultState.known(uuid, difficulty);
        String baseUrl = DungeonTrain.relayBaseUrl();
        WORKER.execute(() -> VaultOpenClient.open(baseUrl, VaultOpenClient.body(uuid, tag.get(), difficulty, base)));
    }

    /**
     * The {@code vault} field for a backup of {@code player} taken now, or null when this run has no vault: Free
     * Play, a test world, a chest that is not a ranked one, a dedicated server, or no install tag. Server thread; no I/O.
     *
     * @param liveSlot the Ender Chest slot the backup says is live
     * @param trigger  the backup's trigger: a logout or server stop hands the vault back
     */
    @Nullable
    public static JsonObject fieldFor(ServerPlayer player, @Nullable String liveSlot, String trigger) {
        try {
            if (!FMLEnvironment.dist.isClient()) return null;
            String difficulty = difficultyOf(player, liveSlot);
            if (difficulty == null || !(player.level() instanceof ServerLevel level)) return null;
            Optional<String> tag = InstallTag.get();
            if (tag.isEmpty()) return null;
            Keys keys = new Keys(liveSlot, DungeonChestStore.profileKey(player), TributeRoomKeys.keyFor(level, player), difficulty);
            MarketService.WorldCount world = MarketService.worldCount();
            return field(tag.get(), difficulty, keys, VaultState.known(player.getUUID(), difficulty),
                world == null ? null : world.worldId(), world == null ? -1 : world.counter(), releases(trigger));
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] Vault field for {} left out: {}", player.getGameProfile().getName(), e.toString());
            return null;
        }
    }

    /** The difficulty whose vault {@code player} is on, or null when this run has none. */
    @Nullable
    private static String difficultyOf(ServerPlayer player, @Nullable String liveSlot) {
        if (liveSlot == null || RunIntegrity.isOffRecord(player) || !ChestGuard.isRanked(liveSlot)) return null;
        return DifficultyPartition.keyFor(player.level());
    }

    /** Whether a backup taken for {@code trigger} is the player leaving. Pure. */
    static boolean releases(String trigger) {
        return "logout".equals(trigger) || "server_stop".equals(trigger);
    }

    /** The field itself. {@code worldId} null leaves the world out. Pure. */
    static JsonObject field(String tag, String difficulty, Keys keys, @Nullable Long base,
                            @Nullable String worldId, long counter, boolean release) {
        JsonObject k = new JsonObject();
        k.addProperty("ender", keys.ender());
        k.addProperty("profile", keys.profile());
        k.addProperty("room", keys.room());
        k.addProperty("perks", keys.perks());
        JsonObject o = new JsonObject();
        o.addProperty("v", SCHEMA);
        o.addProperty("tag", tag);
        o.addProperty("difficulty", difficulty);
        o.add("keys", k);
        if (base != null) o.addProperty("base", base);
        if (worldId != null && counter >= 0) {
            JsonObject w = new JsonObject();
            w.addProperty("id", worldId);
            w.addProperty("counter", counter);
            o.add("world", w);
        }
        if (release) o.addProperty("release", true);
        return o;
    }

    /**
     * The relay took a player backup: remember the number it gave the vault, when it gave one. {@code sent} is the
     * body that went up. Off the server thread (the spool's send thread). Never throws.
     */
    public static void answered(String sent, String answer) {
        try {
            JsonObject vault = objectAt(answer, FIELD);
            JsonObject body = JsonParser.parseString(sent).getAsJsonObject();
            if (vault == null || !body.has(FIELD) || !body.has("uuid")) return;
            String raw = body.get("uuid").getAsString();
            UUID uuid = UUID.fromString(raw.replaceFirst("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})", "$1-$2-$3-$4-$5"));
            VaultState.set(uuid, vault.get("difficulty").getAsString(), vault.get("seq").getAsLong());
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] Vault number not read from the relay's answer: {}", e.toString());
        }
    }

    @Nullable
    private static JsonObject objectAt(String json, String key) {
        if (json == null || json.isEmpty()) return null;
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) return null;
        JsonElement at = root.getAsJsonObject().get(key);
        return at != null && at.isJsonObject() ? at.getAsJsonObject() : null;
    }
}
