package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.AdvancementVouch;
import games.brennan.dungeontrain.advancement.BurritoClock;
import games.brennan.dungeontrain.advancement.ProgressBackup;
import games.brennan.dungeontrain.advancement.StartAgainAdvancement;
import games.brennan.dungeontrain.backup.PlayerProgressSnapshot;
import games.brennan.dungeontrain.cheat.ProfileIntegrity;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.narrative.PluralRules;
import games.brennan.dungeontrain.net.relay.ProgressHeadClient;
import games.brennan.dungeontrain.discord.WorldInfoReporter;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Progress follows the player: once per login, whatever advancements the relay holds for them from
 * their own games (dp-relay {@code player-progress-head.js}) are added to this computer's or server's
 * copy, so joining a server, a LAN world or a second computer no longer starts from none.
 *
 * <p>It only adds, through the same merge an admin restore uses ({@link ProgressBackup#restore}): what
 * arrives is held on trust until the relay vouches for it ({@link AdvancementVouch}), which is asked
 * again straight after. Perk unlocks are not part of it: they are spent, not earned. Nor is anything an
 * advancement reset cleared here ({@link #withoutReset}): the player chose to earn that again.</p>
 *
 * <p>Asked {@value #SETTLE_TICKS} ticks into the session, not at login: by then the player's internet
 * consent has synced ({@link NetworkConsentMirror}) and the login handlers have finished with their
 * advancements. Without consent, with the relay off, or for a profile the game caught edited, nothing
 * is asked. An unreachable relay changes nothing.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ProgressFollow {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** 30 seconds in-world, as {@link InventoryRestoreEvents} waits. */
    static final int SETTLE_TICKS = 20 * 30;
    private static final int CHECK_INTERVAL_TICKS = 20;
    static final String ADDED_KEY = "chat.dungeontrain.progress_follow.added";

    /** Players who have logged in and not been asked about yet. Server thread only. */
    private static final Set<UUID> WAITING = new HashSet<>();
    private static int tick = 0;

    private ProgressFollow() {}

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) WAITING.add(player.getUUID());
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
            if (!settled(player.tickCount, player.isAlive())) continue;
            it.remove();
            if (mayAsk(player)) ask(server, player.getUUID());
        }
    }

    /** Whether a player has been in the world long enough to be asked about. Pure. */
    static boolean settled(int tickCount, boolean alive) {
        return alive && tickCount >= SETTLE_TICKS;
    }

    private static boolean mayAsk(ServerPlayer player) {
        return DungeonTrainConfig.isWorldInfoToRelay()
            && NetworkConsentMirror.isGranted(player)
            && !ProfileIntegrity.isTainted(player.getUUID());
    }

    private static void ask(MinecraftServer server, UUID uuid) {
        ProgressHeadClient.fetch(uuid, list -> server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player != null) apply(player, list);
        }));
    }

    /** Add {@code list} to {@code player}'s own advancements and say so if anything was new. Server thread. */
    static void apply(ServerPlayer player, Map<String, PlayerProgressSnapshot.Advancements> list) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        UUID uuid = player.getUUID();
        Map<String, PlayerProgressSnapshot.Advancements> usable = usable(list);
        if (usable.keySet().stream().anyMatch(profile -> hasReset(uuid, profile))) {
            usable = withoutReset(usable, profile -> hasReset(uuid, profile),
                StartAgainAdvancement.resetIds(server.getAdvancements()));
        }
        if (usable.isEmpty() || ProfileIntegrity.isTainted(player.getUUID())) return;
        try {
            int added = ProgressBackup.restore(player, usable);
            if (added <= 0) return;
            LOGGER.info("[DungeonTrain] {} gained {} advancement(s) from their other games.",
                player.getGameProfile().getName(), added);
            player.sendSystemMessage(PluralRules.clause(WorldInfoReporter.clientLanguage(player), ADDED_KEY, added)
                .withStyle(ChatFormatting.GREEN));
            // What arrived is on trust; the ones the relay saw earned cleanly count as earned again at once.
            AdvancementVouch.onLogin(player);
        } catch (RuntimeException e) {
            LOGGER.error("[DungeonTrain] Adding {}'s advancements from their other games failed",
                player.getGameProfile().getName(), e);
        }
    }

    /** Whether the player has reset {@code profile}'s advancements here, this session or any earlier one. */
    private static boolean hasReset(UUID uuid, String profile) {
        return BurritoClock.attempt(uuid, profile) > 1;
    }

    /**
     * {@code list} without what a reset cleared, in the profiles the player has reset. The relay's list
     * only grows, so it still holds everything from before the reset, and adding that back would undo it.
     * It cannot say which of those were earned again since, so none come; what a reset leaves alone still
     * does. Pure; a new map.
     */
    static Map<String, PlayerProgressSnapshot.Advancements> withoutReset(
            Map<String, PlayerProgressSnapshot.Advancements> list, Predicate<String> reset, Set<ResourceLocation> cleared) {
        Map<String, PlayerProgressSnapshot.Advancements> out = new LinkedHashMap<>();
        list.forEach((profile, held) -> {
            if (!reset.test(profile)) {
                out.put(profile, held);
                return;
            }
            Map<ResourceLocation, Set<String>> criteria = new LinkedHashMap<>(held.criteria());
            criteria.keySet().removeAll(cleared);
            PlayerProgressSnapshot.Advancements left = new PlayerProgressSnapshot.Advancements(
                without(held.granted(), cleared), without(held.absorbed(), cleared), criteria, held.tainted());
            if (!left.isEmpty()) out.put(profile, left);
        });
        return out;
    }

    private static Set<ResourceLocation> without(Set<ResourceLocation> ids, Set<ResourceLocation> cleared) {
        return ids.stream().filter(id -> !cleared.contains(id)).collect(Collectors.toSet());
    }

    /** {@code list} without the profiles that must not travel: ones marked edited, and empty ones. Pure; a new map. */
    static Map<String, PlayerProgressSnapshot.Advancements> usable(Map<String, PlayerProgressSnapshot.Advancements> list) {
        Map<String, PlayerProgressSnapshot.Advancements> out = new LinkedHashMap<>();
        if (list == null) return out;
        list.forEach((profile, advancements) -> {
            if (advancements != null && !advancements.tainted() && !advancements.isEmpty()) out.put(profile, advancements);
        });
        return out;
    }
}
