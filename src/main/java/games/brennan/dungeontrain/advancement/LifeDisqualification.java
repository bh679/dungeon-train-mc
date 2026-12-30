package games.brennan.dungeontrain.advancement;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.LifeDisqualifiedPacket;
import games.brennan.dungeontrain.player.MinionKill;
import games.brennan.dungeontrain.player.PlayerRunState;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The advancements a single action can rule out for the rest of the current life, and the
 * per-player evaluation of which of them are ruled out right now.
 *
 * <p>Most "in a single life" advancements (carriage counts, biome tiers, no-chest streaks) reset
 * on death but can never be <em>lost</em> mid-life — a streak simply restarts. The ones listed in
 * {@link #RULES} are different: dealing damage, opening an ender chest (or another stash) or burning the
 * starting book closes them until the next life. The advancements screen greys those out and adds a red
 * line to their hint; a player who has chosen to track one is told the moment it is lost.</p>
 *
 * <p>Nothing here is stored. Every rule reads the per-life state the game already persists
 * ({@link PlayerRunState#harmedNobody()}, {@link ModDataAttachments#OPENED_ENDER_CHEST_THIS_LIFE},
 * {@link ModDataAttachments#STARTING_BOOK_BURNED_THIS_LIFE}), so a relog mid-life re-derives the
 * same answer and respawn clears it for free. The client only ever holds a mirror, pushed by
 * {@link #sync} / {@link #notify}.</p>
 *
 * <p>An earned advancement is never reported as disqualified — the rule is moot once it is done.</p>
 *
 * <p>A second, softer family lives here too: {@link #STREAK_IDS}, the advancements that count
 * carriages (or chests) <em>since</em> the last chest opened / block broken / repeat chest. Those
 * are never lost for a life — the count just restarts — so they are never in {@link #current} and
 * never faded; the player can track them and is told when the streak resets instead.</p>
 *
 * <p><b>Paused in the tribute room.</b> The visit after death respawns the player into their room, so the
 * new life has begun, but nothing done there counts: the kit hands back the old life's armour and apples,
 * and editing the room breaks blocks and opens chests. While {@link #isPaused} nothing is reported lost,
 * no streak reset is sent and nothing reads as ruled out; on the way out the life's state is reset again
 * ({@code AchievementEvents#resetLifeState}), so the life on the train starts with every challenge open.</p>
 */
public final class LifeDisqualification {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final ResourceLocation CONTAINED_LOOP = dt("dungeon_train/contained_loop");

    public static final ResourceLocation NO_CONTAINER_100 = dt("dungeon_train/no_container_100");
    public static final ResourceLocation NO_CONTAINER_1000 = dt("dungeon_train/no_container_1000");
    public static final ResourceLocation NO_BREAK_100 = dt("dungeon_train/no_break_100");
    public static final ResourceLocation NO_BREAK_1000 = dt("dungeon_train/no_break_1000");
    public static final ResourceLocation CHESTS_100_UNIQUE = dt("dungeon_train/chests_100_unique");

    /** The chest-free streak tiers — reset together by opening a chest or barrel. */
    public static final List<ResourceLocation> CONTAINER_STREAK = List.of(NO_CONTAINER_100, NO_CONTAINER_1000);
    /** The break-free streak tiers — reset together by breaking any block. */
    public static final List<ResourceLocation> BREAK_STREAK = List.of(NO_BREAK_100, NO_BREAK_1000);
    /** The distinct-chests streak — reset by opening the same chest twice. */
    public static final List<ResourceLocation> CHEST_STREAK = List.of(CHESTS_100_UNIQUE);

    /**
     * The Dungeon Totems carriage streaks ({@link TotemJourneyAdvancements}): a full stack held, reset by letting
     * go; a zombie ride, reset by a cure that comes too early.
     */
    public static final List<ResourceLocation> TOTEM_STREAKS = List.of(
        dt("dungeon_train/party_of_one"), dt("dungeon_train/seeing_red"),
        dt("dungeon_train/undead_commuter"), dt("dungeon_train/heart_of_stone"));

    /** Streak advancements: trackable, told about on reset, never ruled out for a life. */
    private static final List<ResourceLocation> STREAK_IDS = Stream.concat(
            Stream.of(NO_CONTAINER_100, NO_CONTAINER_1000, NO_BREAK_100, NO_BREAK_1000, CHESTS_100_UNIQUE),
            TOTEM_STREAKS.stream())
        .toList();

    /** Disqualification rules, in tree order. Insertion order is what the client receives. */
    private static final Map<ResourceLocation, Predicate<ServerPlayer>> RULES = buildRules();

    private LifeDisqualification() {}

    private static Map<ResourceLocation, Predicate<ServerPlayer>> buildRules() {
        Map<ResourceLocation, Predicate<ServerPlayer>> rules = new LinkedHashMap<>();
        Predicate<ServerPlayer> harmedSomeone = p -> !runState(p).harmedNobody();
        rules.put(PacifistAdvancement.ID_100, harmedSomeone);
        rules.put(PacifistAdvancement.ID_250, harmedSomeone);
        rules.put(PacifistAdvancement.ID_1000, harmedSomeone);
        rules.put(CONTAINED_LOOP,
            p -> p.getData(ModDataAttachments.OPENED_ENDER_CHEST_THIS_LIFE.get()));
        rules.put(FarStartAdvancement.ID,
            p -> p.getData(ModDataAttachments.STARTING_BOOK_BURNED_THIS_LIFE.get()));
        Predicate<ServerPlayer> heldApple = p -> p.getData(ModDataAttachments.HELD_APPLE_THIS_LIFE.get());
        Predicate<ServerPlayer> ateNonMelon = p -> p.getData(ModDataAttachments.ATE_NON_MELON_THIS_LIFE.get());
        Predicate<ServerPlayer> woreArmor = p -> p.getData(ModDataAttachments.WORE_ARMOR_THIS_LIFE.get());
        LifeChallengeAdvancements.APPLE_TIERS.forEach(id -> rules.put(id, heldApple));
        LifeChallengeAdvancements.MELON_TIERS.forEach(id -> rules.put(id, ateNonMelon));
        LifeChallengeAdvancements.NAKED_TIERS.forEach(id -> rules.put(id, woreArmor));
        Predicate<ServerPlayer> brokeAnyRule = AllAtOnceAdvancement::anyRuleBroken;
        AllAtOnceAdvancement.TIERS.forEach(id -> rules.put(id, brokeAnyRule));
        return java.util.Collections.unmodifiableMap(rules); // keeps insertion order (Map.copyOf would not)
    }

    /** The ids a single action can rule out for a life — the client's "trackable" set mirrors this. */
    public static List<ResourceLocation> disqualifiableIds() {
        return List.copyOf(RULES.keySet());
    }

    /** The streak advancements — see {@link #STREAK_IDS}. */
    public static List<ResourceLocation> streakIds() {
        return STREAK_IDS;
    }

    /**
     * A streak just restarted for {@code player}: tell the client which streak advancements it
     * affects, so any the player tracks can raise a "streak reset" toast. Earned tiers are
     * dropped — a reset can't take back what is already done. The disqualified set rides along
     * unchanged, as on every send.
     */
    public static void notifyStreakReset(ServerPlayer player, List<ResourceLocation> streak) {
        if (isPaused(player)) return;
        List<ResourceLocation> fresh = streak.stream()
            .filter(id -> !isEarned(player, id))
            .toList();
        if (fresh.isEmpty()) return;
        PacketDistributor.sendToPlayer(player, new LifeDisqualifiedPacket(current(player), List.of(), fresh, minionKill(player)));
    }

    /** Ids ruled out for {@code player}'s current life that the player has not already earned. */
    public static List<ResourceLocation> current(ServerPlayer player) {
        if (isPaused(player)) return List.of();
        List<ResourceLocation> out = new ArrayList<>();
        for (Map.Entry<ResourceLocation, Predicate<ServerPlayer>> rule : RULES.entrySet()) {
            if (rule.getValue().test(player) && !isEarned(player, rule.getKey())) {
                out.add(rule.getKey());
            }
        }
        return List.copyOf(out);
    }

    /** Push the full current set to the client — on login, respawn, or any time it may have drifted. */
    public static void sync(ServerPlayer player) {
        send(player, current(player), List.of());
    }

    /**
     * A rule just flipped for {@code player}: push the full set plus the ids that are newly lost,
     * so the client can raise a toast for any it is tracking. Earned ids are dropped — losing an
     * advancement you already hold is not news.
     */
    public static void notify(ServerPlayer player, List<ResourceLocation> newlyLost) {
        if (isPaused(player)) return;
        List<ResourceLocation> fresh = newlyLost.stream()
            .filter(id -> !isEarned(player, id))
            .toList();
        send(player, current(player), fresh);
        if (!fresh.isEmpty()) {
            LOGGER.debug("[DungeonTrain] {} disqualified this life from {}", player.getName().getString(), fresh);
        }
    }

    /** The pacifist tiers, as a list — the set the first harm done this life rules out together. */
    public static List<ResourceLocation> pacifistTiers() {
        return List.of(PacifistAdvancement.ID_100, PacifistAdvancement.ID_250, PacifistAdvancement.ID_1000);
    }

    /** Is tracking paused for {@code player}: on their tribute room visit after death, or dead and watching the party? */
    public static boolean isPaused(ServerPlayer player) {
        return TributeRoomVisitSessions.isVisiting(player.getUUID())
            || games.brennan.dungeontrain.player.spectate.DeadSpectators.is(player);
    }

    private static void send(ServerPlayer player, List<ResourceLocation> all, List<ResourceLocation> fresh) {
        PacketDistributor.sendToPlayer(player, new LifeDisqualifiedPacket(all, fresh, List.of(), minionKill(player)));
    }

    /** The kill that ended this life's pacifism, when a summoned or converted mob made it. */
    private static Optional<MinionKill> minionKill(ServerPlayer player) {
        return isPaused(player) ? Optional.empty() : runState(player).minionKill();
    }

    /**
     * Is {@code id} one a minion's kill rules out: the pacifist tiers, and All at Once with them? When the
     * client is told of such a kill and one of these is newly lost, that kill is why: after it, neither
     * family can be lost again this life.
     */
    public static boolean lostToMinionKill(ResourceLocation id) {
        return isPacifistTier(id) || AllAtOnceAdvancement.TIERS.contains(id);
    }

    public static boolean isPacifistTier(ResourceLocation id) {
        return pacifistTiers().contains(id);
    }

    private static boolean isEarned(ServerPlayer player, ResourceLocation id) {
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        AdvancementHolder holder = server.getAdvancements().get(id);
        if (holder == null) return false;
        return player.getAdvancements().getOrStartProgress(holder).isDone();
    }

    private static PlayerRunState runState(ServerPlayer player) {
        return player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
    }

    private static ResourceLocation dt(String path) {
        return ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, path);
    }
}
