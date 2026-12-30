package games.brennan.dungeontrain.difficulty;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.player.PlayerRunState;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared difficulty-progression math: how far the current run has progressed,
 * used to pick a {@link DifficultyTier}. Extracted from
 * {@code MobDifficultyEvents} so both the carriage-mob applier and the PlayerMob
 * group spawner scale off the same value ("same difficulty scale as mobs").
 */
public final class DifficultyProgression {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Loot prefab id handed out in place of the rich treasure prefabs during the first band. */
    private static final String STARTER_LOOT_PREFAB_ID = "starter";

    /**
     * Rich treasure loot prefab ids downgraded to {@link #STARTER_LOOT_PREFAB_ID} while the run
     * is still in the first band. Lower-cased for case-insensitive matching (ids are normalized
     * to lower case by {@code LootPrefabStore.load}).
     */
    private static final Set<String> FIRST_BAND_DOWNGRADE_LOOT_IDS = Set.of("loot", "loot_irongold");

    private DifficultyProgression() {}

    /**
     * Raw signed {@link PlayerRunState#travelledCarriageIndex()} of the deepest player
     * {@code serverLevel}'s mobs are for, with <strong>no</strong> difficulty offset applied: the
     * players in that level, or everyone online when the level holds none (carriages generating
     * while the party stands in another dimension). Every player books their own carriages, so
     * this is the deepest rider's own count. Tier math downstream uses {@code abs(...)}. Returns 0
     * when no players are online. The {@code /dungeontrain difficulty} command re-anchors its
     * offset against this raw value.
     */
    public static int rawMaxTravelledCarriageIndex(ServerLevel serverLevel) {
        return deepest(travelledOf(serverLevel.players()),
            travelledOf(serverLevel.getServer().getPlayerList().getPlayers()));
    }

    private static List<Integer> travelledOf(List<ServerPlayer> players) {
        List<Integer> counts = new ArrayList<>(players.size());
        for (ServerPlayer player : players) {
            counts.add(player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).travelledCarriageIndex());
        }
        return counts;
    }

    /**
     * The signed count furthest from zero among {@code inLevel}, or among {@code online} when
     * {@code inLevel} is empty; 0 when both are. Pure.
     */
    static int deepest(List<Integer> inLevel, List<Integer> online) {
        int max = 0;
        for (int travelled : inLevel.isEmpty() ? online : inLevel) {
            if (Math.abs(travelled) > Math.abs(max)) max = travelled;
        }
        return max;
    }

    /**
     * Deepest player's travelled-carriage value <strong>with the
     * {@link DungeonTrainConfig#getDifficultyTravelledOffset() difficulty offset}
     * applied</strong> ({@link #effectiveTravelled}). This is the single chokepoint
     * every live-progress difficulty consumer reads — mob-gear tier, the onboarding
     * stage gate, the starter-loot window, and villager trade caps — so an admin
     * offset shifts them all together. Entities spawned during world load (no players
     * online) default to the offset applied to 0.
     */
    public static int maxTravelledCarriageIndex(ServerLevel serverLevel) {
        return effectiveTravelled(rawMaxTravelledCarriageIndex(serverLevel));
    }

    /**
     * A raw travelled-carriage value shifted by the configured
     * {@link DungeonTrainConfig#getDifficultyTravelledOffset() difficulty offset} — the
     * game treats the player as having travelled this many extra carriages for all
     * difficulty/HUD/achievement purposes. With the default offset of 0 this returns
     * {@code rawTravelled} unchanged.
     */
    public static int effectiveTravelled(int rawTravelled) {
        return rawTravelled + DungeonTrainConfig.getDifficultyTravelledOffset();
    }

    /**
     * The travelled-carriage offset that makes the effective difficulty tier become
     * exactly {@code requestedTier} right now, given the leader's current
     * {@code rawTravelled}. Solves {@code effectiveTier(rawTravelled + offset) == requestedTier}
     * by targeting the low end of the requested tier's carriage range
     * ({@code (requestedTier + delay) * carriagesPerTier}) and subtracting current raw
     * progress. Pure (params in) so it is unit-testable without a config bootstrap; the
     * command passes the live {@link DungeonTrainConfig#getCarriagesPerTier()} /
     * {@link DungeonTrainConfig#getProgressionLevelDelay()} values.
     */
    public static int travelledOffsetForRequestedTier(int requestedTier, int rawTravelled,
                                                       int carriagesPerTier, int progressionLevelDelay) {
        int target = (requestedTier + Math.max(0, progressionLevelDelay)) * Math.max(1, carriagesPerTier);
        return target - rawTravelled;
    }

    /**
     * Raw geometric difficulty tier for a signed travelled-carriage value, with
     * <strong>no</strong> progression delay applied:
     * {@code abs(travelled) / max(1, carriagesPerTier)}. Pure (params in) so it is
     * unit-testable without a NeoForge config bootstrap. Difficulty scaling keys off
     * {@link #effectiveTier} / {@link #tierForTravelled}; the gentle-onboarding stages
     * ({@link #onboardingStage}) key off raw travelled-carriage counts directly.
     */
    static int rawTier(int travelled, int carriagesPerTier) {
        return Math.abs(travelled) / Math.max(1, carriagesPerTier);
    }

    /**
     * Effective difficulty tier: {@code max(0, rawTier(travelled) - delay)}. Shifting
     * the raw tier down by {@code delay} levels delays the whole progression curve
     * (mob gear, potion effects, villager trade caps, boarding HUD) by that many
     * levels. Pure (params in) so it is unit-testable.
     */
    static int effectiveTier(int travelled, int carriagesPerTier, int delay) {
        return Math.max(0, rawTier(travelled, carriagesPerTier) - Math.max(0, delay));
    }

    /**
     * Difficulty tier for a signed travelled-carriage value, delayed by the configured
     * {@link DungeonTrainConfig#getProgressionLevelDelay()} levels. This is the
     * boarding-HUD "Diff-Level" and the value {@link DifficultyApplier} and
     * {@code BoardingProgressEvents} derive — centralized here so every consumer shares
     * one (delayed) formula.
     */
    public static int tierForTravelled(int travelled) {
        if (!isPlausiblePosition(travelled)) {
            reportImplausiblePosition(travelled);
            return 0;
        }
        return effectiveTier(travelled,
                DungeonTrainConfig.getCarriagesPerTier(),
                DungeonTrainConfig.getProgressionLevelDelay());
    }

    /**
     * Largest magnitude any real carriage index — or carriage-equivalent position — can have.
     *
     * <p>Minecraft's world border sits at 29,999,984 blocks, and a carriage is at least one block
     * long, so no position on the track can exceed this however far a run goes. It is a bound on
     * what the world can physically contain, not a difficulty ceiling: a legitimately deep run is
     * never touched by it.</p>
     */
    public static final int MAX_PLAUSIBLE_POSITION_INDEX = 30_000_000;

    /**
     * Whether {@code index} could be a position on the track at all. Pure (params in) so it is
     * unit-testable without a NeoForge bootstrap, like {@link #rawTier} and {@link #shiftedPosition}.
     */
    static boolean isPlausiblePosition(int index) {
        // Not Math.abs: abs(Integer.MIN_VALUE) is itself negative, which would pass the test.
        return index >= -MAX_PLAUSIBLE_POSITION_INDEX && index <= MAX_PLAUSIBLE_POSITION_INDEX;
    }

    /** Call sites already reported, so one bad frame logs once rather than once per rolled item. */
    private static final Set<String> REPORTED_IMPLAUSIBLE = ConcurrentHashMap.newKeySet();

    /** Bound on {@link #REPORTED_IMPLAUSIBLE} — a diagnostic must never become the leak it reports. */
    private static final int MAX_REPORTED_SITES = 64;

    /** How far down to look for the offending frame. Deep enough to clear lambda and stream noise. */
    private static final int MAX_WALK_DEPTH = 24;

    /** This package — the frames doing the asking, never the ones holding the bug. */
    private static final String DIFFICULTY_PACKAGE = "games.brennan.dungeontrain.difficulty.";

    /** Whether {@code className} is this package's own plumbing. Pure, for unit tests. */
    static boolean isDifficultyFrame(String className) {
        return className.startsWith(DIFFICULTY_PACKAGE);
    }

    /**
     * Whether a frame is worth naming as the culprit: the mod's own code, outside this package.
     * Everything else on the stack — JDK stream internals, a test harness, a lambda trampoline —
     * is scaffolding between the real call site and here. Pure, for unit tests.
     */
    static boolean isAttributableFrame(String className) {
        return className.startsWith("games.brennan.") && !isDifficultyFrame(className);
    }

    /**
     * Say — loudly, and once per call site — that something handed the difficulty frame a number
     * that is not a position.
     *
     * <p><b>Why this exists.</b> Three separate bugs have now been one shape: a hash, a world-X or a
     * {@code nanoTime} salt reaching {@link #positionTier}, which read it as a distance travelled and
     * returned a tier in the millions. {@code ItemStatLevelScaling} then added a multi-million flat
     * bonus to the item's primary AIS stat — a diamond chestplate with four million armour — and
     * {@code EnchantLevelCap}'s progression clamp went inert. Each was found by reading code
     * backwards from a screenshot. This makes the next one announce itself instead.</p>
     *
     * <p>The {@link StackWalker} is the whole point: the number alone says a frame is wrong, not
     * which one. It runs only on the failure branch — {@link #tierForTravelled} is called millions
     * of times a session, and the plausibility test in front of this is two comparisons.</p>
     *
     * <p>Package-private rather than private so a test can prove it does not throw. It runs only on
     * the failure branch, which is the one moment a fault in it would be most expensive: a
     * diagnostic that raises turns a loot bug into a crash.</p>
     */
    static void reportImplausiblePosition(int index) {
        String caller = StackWalker.getInstance().walk(frames -> {
            // Everything below this frame, minus this package — the frames that could hold the bug.
            java.util.List<StackWalker.StackFrame> outside = frames
                .filter(f -> !isDifficultyFrame(f.getClassName()))
                .limit(MAX_WALK_DEPTH)
                .toList();
            // Prefer the nearest frame that is OUR code: the immediate caller is often a lambda, a
            // stream internal or a test-harness wrapper, and naming one of those would defeat the
            // point of walking the stack at all.
            return outside.stream()
                .filter(f -> isAttributableFrame(f.getClassName()))
                .findFirst()
                .or(() -> outside.stream().findFirst())
                .map(f -> f.getClassName() + "." + f.getMethodName() + ":" + f.getLineNumber())
                .orElse("unknown");
        });
        // Racy against the size check, which is fine: the cap is a leak guard, not a quota.
        if (REPORTED_IMPLAUSIBLE.size() >= MAX_REPORTED_SITES || !REPORTED_IMPLAUSIBLE.add(caller)) {
            return;
        }
        LOGGER.error("[DungeonTrain] Difficulty frame got {} from {}, which cannot be a position on"
                + " the track (max {}). Treating it as tier 0 so nothing rolls impossible stats."
                + " This is a bug at that call site: it is passing a seed, a hash or a world-X where"
                + " a carriage index belongs. Reported once per call site.",
            index, caller, MAX_PLAUSIBLE_POSITION_INDEX);
    }

    /**
     * Current difficulty tier: {@link #maxTravelledCarriageIndex} (already
     * offset-inclusive) mapped through {@link #tierForTravelled}. Returns 0 when no
     * players are online and no offset is set.
     */
    public static int currentTier(ServerLevel serverLevel) {
        return tierForTravelled(maxTravelledCarriageIndex(serverLevel));
    }

    /** {@code player}'s own level: how far they have travelled this life, not the server's leader. */
    public static int playerTier(ServerPlayer player) {
        return tierForTravelled(effectiveTravelled(
            player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).travelledCarriageIndex()));
    }

    /** The carriage of their life a player reaches {@code tier} at ({@link #playerTier}), 0 if they start there. */
    public static int carriageForTier(int tier) {
        return carriageForTier(tier, DungeonTrainConfig.getDifficultyTravelledOffset(),
            DungeonTrainConfig.getCarriagesPerTier(), DungeonTrainConfig.getProgressionLevelDelay());
    }

    /** {@link #carriageForTier(int)} for the given settings: {@code offset} is the admin's head start. Pure. */
    static int carriageForTier(int tier, int offset, int carriagesPerTier, int progressionLevelDelay) {
        if (tier <= 0) return 0;
        return Math.max(0, travelledOffsetForRequestedTier(tier, offset, carriagesPerTier, progressionLevelDelay));
    }

    /**
     * The template-gate "Diff-Level" of the column at {@code worldX}, derived from position: the
     * carriage-equivalent index there is {@code floorDiv(worldX, carriageLength)} (for a carriage
     * this equals its own pIdx, since the train is anchored at world-X 0), mapped through
     * {@link #positionTier}. Used by the per-template spawn gate
     * ({@link games.brennan.dungeontrain.template.TemplateGate}) so every weighted template kind —
     * carriages, contents, track, pillars, tunnels — shares one position-derived level scale.
     * With no admin difficulty offset this is player-independent and reproducible across reloads;
     * a {@code /dungeontrain difficulty} offset shifts it so the carriage stage that generates
     * ahead re-themes to match (reproducible for a given offset). Reads config via
     * {@link #positionTier}.
     */
    public static int levelAtWorldX(int worldX, int carriageLength) {
        return positionTier(Math.floorDiv(worldX, Math.max(1, carriageLength)));
    }

    /**
     * Effective difficulty tier for a carriage/column at signed {@code positionIndex} (a carriage
     * pIdx or world-X carriage-equivalent), with the
     * {@link DungeonTrainConfig#getDifficultyTravelledOffset() difficulty offset} applied to its
     * absolute distance from the train origin (clamped at 0). This is the <em>position-frame</em>
     * analogue of {@link #effectiveTravelled} (the <em>player-progress</em> frame): it lets an
     * admin difficulty offset shift which stage-gated templates, contents variants, and loot tier a
     * carriage generates with — so cranking difficulty re-themes the carriages generated ahead, not
     * just the mobs riding on them. With the default offset of 0 this is exactly
     * {@code tierForTravelled(abs(positionIndex))} — the original position-derived,
     * reload-reproducible level.
     */
    public static int positionTier(int positionIndex) {
        // Tested on the RAW index, not on the shifted result. shiftedPosition adds the admin offset
        // to an abs(), which for a garbage index near the int ceiling overflows to a negative and is
        // then floored at 0 — so the value reaching tierForTravelled would be a perfectly plausible
        // tier 0 and the tripwire below would never fire. Checking here also means the log names the
        // number the CALLER passed, which is the one whose frame is wrong.
        // A test stamp the author has set a Diff-Level for answers that, wherever it stands.
        int override = games.brennan.dungeontrain.template.TestGate.levelOr(-1);
        if (override >= 0) return override;
        if (!isPlausiblePosition(positionIndex)) {
            reportImplausiblePosition(positionIndex);
            return 0;
        }
        return tierForTravelled(shiftedPosition(positionIndex, DungeonTrainConfig.getDifficultyTravelledOffset()));
    }

    /**
     * Pure {@code max(0, abs(positionIndex) + offset)} — the offset-shifted absolute carriage
     * distance behind {@link #positionTier}. {@code abs} first (position is a magnitude), then the
     * offset, then a floor at 0 so a negative offset (lowered difficulty) can't wrap a small
     * distance back up into a positive tier. Pure (params in) so it is unit-testable.
     */
    static int shiftedPosition(int positionIndex, int offset) {
        return Math.max(0, Math.abs(positionIndex) + offset);
    }

    /**
     * The three-stage gentle-onboarding ramp a carriage hostile falls into, by the lead player's
     * raw travelled-carriage progress. {@link #NO_HOSTILES} (the opening stretch) suppresses
     * authored hostiles entirely; {@link #EASY_MOBS} (the next stretch) replaces them with small
     * slimes / magma cubes; {@link #NORMAL} spawns them as authored. Keys off raw travelled
     * carriages, so it is independent of {@link DungeonTrainConfig#getProgressionLevelDelay()}.
     */
    public enum OnboardingStage { NO_HOSTILES, EASY_MOBS, NORMAL }

    /**
     * Pure onboarding-stage decision over the lead player's signed {@code travelled} progress and
     * the two stage lengths (in carriages). The no-hostiles stage occupies {@code [0, N)} and the
     * easy-mobs (slimes) stage the {@code E} carriages after it, {@code [N, N+E)}; everything from
     * {@code N+E} on is {@link OnboardingStage#NORMAL}. A disabled stage contributes zero length, so
     * e.g. disabling no-hostiles makes slimes start at carriage 0. Uses {@code abs(travelled)} (so
     * backward travel ramps identically) and clamps negative counts to 0. Pure (params in) so it is
     * unit-testable without a config/level bootstrap.
     */
    static OnboardingStage onboardingStage(int travelled,
                                           boolean noHostilesOn, int noHostilesCarriages,
                                           boolean easyMobsOn, int easyMobsCarriages) {
        int t = Math.abs(travelled);
        int noHostilesEnd = noHostilesOn ? Math.max(0, noHostilesCarriages) : 0;
        if (t < noHostilesEnd) return OnboardingStage.NO_HOSTILES;
        int easyMobsEnd = noHostilesEnd + (easyMobsOn ? Math.max(0, easyMobsCarriages) : 0);
        if (t < easyMobsEnd) return OnboardingStage.EASY_MOBS;
        return OnboardingStage.NORMAL;
    }

    /**
     * Whether {@code travelled} is still inside the gentle opening window — the
     * {@code noHostilesCarriages + easyMobsCarriages} carriages spanning both onboarding stages,
     * regardless of the per-stage toggles. Drives the {@link #effectiveLootPrefabId starter-loot}
     * downgrade so loot stays gentle for as long as the combat intro lasts. Pure (params in).
     */
    static boolean inOnboardingWindow(int travelled, int noHostilesCarriages, int easyMobsCarriages) {
        return Math.abs(travelled) < Math.max(0, noHostilesCarriages) + Math.max(0, easyMobsCarriages);
    }

    /**
     * The {@link OnboardingStage} the run is currently in, reading the live config and the
     * furthest-progressed online player. With no players online {@link #maxTravelledCarriageIndex}
     * is 0, so a default-on config reports {@link OnboardingStage#NO_HOSTILES}.
     */
    public static OnboardingStage onboardingStageFor(ServerLevel serverLevel) {
        return onboardingStageAt(maxTravelledCarriageIndex(serverLevel));
    }

    /** The {@link OnboardingStage} a run at {@code travelled} carriages is in, under the live config. */
    public static OnboardingStage onboardingStageAt(int travelled) {
        return onboardingStage(travelled,
                DungeonTrainConfig.getFirstLevelNoHostiles(), DungeonTrainConfig.getFirstLevelNoHostilesCarriages(),
                DungeonTrainConfig.getFirstLevelEasyMobs(), DungeonTrainConfig.getFirstLevelEasyMobsCarriages());
    }

    /**
     * Pure first-band loot downgrade: when {@code downgradeActive} and {@code lootPrefabId} is one
     * of the rich {@link #FIRST_BAND_DOWNGRADE_LOOT_IDS} (case-insensitive), returns
     * {@link #STARTER_LOOT_PREFAB_ID}; otherwise returns {@code lootPrefabId} unchanged. Null-safe.
     * Package-visible so it is unit-testable without a config/level bootstrap.
     */
    static String downgradeLootId(String lootPrefabId, boolean downgradeActive) {
        if (lootPrefabId != null
                && downgradeActive
                && FIRST_BAND_DOWNGRADE_LOOT_IDS.contains(lootPrefabId.toLowerCase(Locale.ROOT))) {
            return STARTER_LOOT_PREFAB_ID;
        }
        return lootPrefabId;
    }

    /**
     * The loot prefab id a carriage chest should actually roll: the rich treasure prefabs
     * ("loot", "loot_irongold") are swapped for the "starter" prefab when
     * {@link DungeonTrainConfig#getFirstLevelStarterLoot()} is enabled and the run is still inside
     * the gentle opening window ({@link #inOnboardingWindow}); every other id (and null) passes
     * through unchanged.
     */
    public static String effectiveLootPrefabId(ServerLevel serverLevel, String lootPrefabId) {
        return downgradeLootId(lootPrefabId,
                DungeonTrainConfig.getFirstLevelStarterLoot()
                        && inOnboardingWindow(maxTravelledCarriageIndex(serverLevel),
                                DungeonTrainConfig.getFirstLevelNoHostilesCarriages(),
                                DungeonTrainConfig.getFirstLevelEasyMobsCarriages()));
    }

    /** Outcome of the first-band hostile substitution decision: spawn the authored mob unchanged
     *  ({@link #NONE}), or replace it with a small {@link #SLIME} or {@link #MAGMA_CUBE}. */
    public enum FirstBandSubstitute { NONE, SLIME, MAGMA_CUBE }

    /**
     * Pure first-band substitution decision, in precedence order:
     * <ol>
     *   <li>{@code neverSubstitute} mobs (e.g. zombified piglin) always spawn as authored
     *       ({@link FirstBandSubstitute#NONE}) — they're never downgraded, in any dimension.</li>
     *   <li>{@code magmaInNetherOnly} mobs (e.g. piglin / piglin brute) become a magma cube inside
     *       the Nether but spawn as authored ({@link FirstBandSubstitute#NONE}) anywhere else.</li>
     *   <li>Everything else becomes a {@link FirstBandSubstitute#MAGMA_CUBE} when {@code magmaMob},
     *       otherwise a small {@link FirstBandSubstitute#SLIME}.</li>
     * </ol>
     * Pure over its four booleans (tag membership + dimension, resolved by the caller) so it is
     * unit-testable without a level/config bootstrap.
     */
    public static FirstBandSubstitute firstBandSubstitute(boolean neverSubstitute,
                                                          boolean magmaInNetherOnly,
                                                          boolean magmaMob, boolean nether) {
        if (neverSubstitute) return FirstBandSubstitute.NONE;
        if (magmaInNetherOnly && !nether) return FirstBandSubstitute.NONE;
        return magmaMob ? FirstBandSubstitute.MAGMA_CUBE : FirstBandSubstitute.SLIME;
    }
}
