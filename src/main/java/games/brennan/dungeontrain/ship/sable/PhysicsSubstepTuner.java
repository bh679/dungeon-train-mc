package games.brennan.dungeontrain.ship.sable;

import dev.ryanhcode.sable.physics.config.PhysicsConfigData;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.RagdollBridge;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Adaptively lowers Sable's per-level physics {@code substepsPerTick} on long trains, and on any
 * train whose physics is measurably slow, to keep server-tick cost under budget.
 *
 * <p><b>Why (issue #642, memory {@code project_sable_physics_shared_scene_resident_scaling}).</b>
 * Sable runs one Rapier scene per {@link ServerLevel} and steps every resident
 * carriage sub-level together; measured live, {@code MSPT ≈ 26.4ms + 0.65ms ×
 * resident-sub-levels}. {@code SubLevelPhysicsSystem.tickPipelinePhysics} reads
 * {@code config.substepsPerTick} live as its loop bound and runs the <em>entire</em>
 * per-substep block — the four {@code getAllSubLevels()} pre-physics loops plus
 * the native {@code physicsTick()} ({@code Rapier3D.step}) — that many times.
 * Dropping 2→1 therefore halves the whole physics cost, native and Java alike.</p>
 *
 * <p><b>Why adaptive.</b> Substeps only matter to Rapier's solver, and a train gives it nothing to
 * solve: every carriage is a kinematic body teleported once per tick from
 * {@code SableManagedShip.applyTickOutput}, and riders/mobs/loot meet the deck through Sable's own
 * entity collision, which reads the pose rather than solver output. The bodies that are solved are
 * ragdolls ({@link DeathBodyRagdoll}, and any a player makes): jointed, dynamic, and stepped at 50 ms
 * instead of 25 ms on a single substep. So Sable's baseline is kept wherever physics is cheap, and
 * hysteresis avoids flapping at the boundaries.</p>
 *
 * <p><b>Why the band sits at 12/8.</b> The original 24/18 was set for dedicated servers
 * and never engaged in single-player, whose integrated-server view distance caps the
 * resident train at ~18–22 sub-levels — exactly the regime where a survival rider
 * mines and fights. Measured there (2026-09-18): ~70% of the server thread inside
 * {@code Rapier3D.step}, MSPT 40–105 ms, and every survival dig landing seconds late
 * because {@code ServerPlayerGameMode} counts break time in <em>server</em> ticks.
 * Twelve engages for any real train while leaving the 3–8 sub-level spawn-up phase
 * alone.</p>
 *
 * <p><b>Why measured time as well.</b> Length says little about cost on a slow or busy CPU: player logs
 * of 9-16 Dec 2026 held 742 two-second windows over 25 ms of physics at 2 substeps, on trains the band
 * above never touches. So physics at or over {@link #SLOW_MS} for {@link #SLOW_WINDOWS} windows running
 * lowers the substeps at any length. Lowering them shrinks the very number being watched (to 0.4-0.75
 * of it, measured), so the way back is far below the way in: {@link #QUIET_MS} at one substep is 10 ms
 * at most at two. Two windows, not one, because {@link PhysicsStepTimer} is not drained while no train
 * exists and its first window after that can read high.</p>
 *
 * <p><b>Why a ragdoll gets the baseline while it lands.</b> At one substep a hard landing can drive a
 * body's parts into solid deck and leave them there (2 of 24 varied falls on a long train, 0 of 24 at
 * two; measured, Dec 2026). So a new ragdoll gives any lowered level its baseline back for
 * {@link #LANDING_TICKS}, from the tick it appears: a window is 2 s, longer than the fall. Only while it
 * lands, because a body lies there until its player respawns, up to 15 minutes, and one at rest is fine
 * at one substep. {@link #tickLanding} lays this over the mode, which carries on underneath.</p>
 *
 * <p><b>Why this is safe (and not the #642 freeze that crashes).</b> This only
 * mutates a per-level config field via public Sable API — it never removes a body
 * from the physics scene, never unloads a sub-level, and never touches residency,
 * so the cull→reload jitter/vanish fixes (#628/#630/#623) are untouched. The field
 * is read live each tick and {@link SubLevelPhysicsSystem#getConfig()} returns the
 * live object, so mutating it takes effect next tick with no {@code updateConfigFrom}
 * (that only pushes solver params to native).</p>
 *
 * <p>The durable fix — dropping the ~35/38 needlessly-simulated bodies entirely —
 * is a separate DT-side mixin follow-up; substeps only halves the per-body cost, it
 * does not stop the O(bodies) climb.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PhysicsSubstepTuner {

    private static final Logger JITTER_LOGGER =
        LoggerFactory.getLogger("games.brennan.dungeontrain.jitter");

    /**
     * Drop to {@link #LOW_SUBSTEPS} at or above this resident sub-level count. The captured
     * baseline can return at or below {@link #LOW_WATER}, once physics is quiet too; the gap
     * between them is hysteresis. Read the live {@code [mspt]} line's {@code physMs=} field to
     * re-tune: it is the per-tick cost of the substep block this class halves.
     * Package-private so the pure-logic test tracks them.
     */
    static final int HIGH_WATER = 12;
    static final int LOW_WATER = 8;
    /** Physics this slow (mean native step, ms per tick over one window) counts towards dropping. */
    static final double SLOW_MS = 15.0;
    /** Slow windows in a row before dropping. A window is 40 ticks. */
    static final int SLOW_WINDOWS = 2;
    /** Physics this cheap, measured at {@link #LOW_SUBSTEPS}, counts towards restoring. */
    static final double QUIET_MS = 4.0;
    /** Quiet windows in a row, all at or below {@link #LOW_WATER}, before restoring. */
    static final int QUIET_WINDOWS = 5;
    /** The reduced substep count applied on long or slow trains. */
    static final int LOW_SUBSTEPS = 1;
    /** How long a new ragdoll holds the baseline: 10 s, room for a long fall and for the body to settle. */
    static final int LANDING_TICKS = 200;

    /**
     * Master switch. {@code /dungeontrain debug substep-tuner <on|off>} drives the Gate 2
     * matched-toggle A/B (same ride, compare {@code [mspt] physMs=} at equal {@code carriages=})
     * and doubles as a safety valve. When off, the next reconcile restores the captured baseline.
     * Command thread writes, server thread reads — hence {@code volatile}, as with
     * {@link PhysicsFreezeController#ENABLED}.
     */
    public static volatile boolean ENABLED = true;

    // Last reconcile snapshot, for the status command.
    private static volatile int lastResidents;
    private static volatile int lastSubsteps;
    private static volatile double lastPhysMs;
    private static volatile Reason lastReason = Reason.NONE;
    private static volatile int lastLandingTicks;

    /**
     * The level's original {@code substepsPerTick}, captured once (before we ever
     * lower it) so we restore Sable's genuine default rather than assuming 2.
     */
    private static final Map<ResourceKey<Level>, Integer> BASELINE_BY_LEVEL = new HashMap<>();
    /** Each tuned level's mode: whether it is held below baseline, and the streaks towards changing that. */
    private static final Map<ResourceKey<Level>, Mode> MODE_BY_LEVEL = new HashMap<>();

    /** Each level's ragdoll landing spell. */
    private static final Map<ResourceKey<Level>, Landing> LANDING_BY_LEVEL = new HashMap<>();

    private PhysicsSubstepTuner() {}

    /** What put a level on {@link #LOW_SUBSTEPS}. */
    public enum Reason { NONE, LENGTH, TIME }

    /**
     * One level's state between windows. {@code reason} is {@link Reason#NONE} at baseline;
     * {@code streak} counts slow windows there, and quiet windows while lowered.
     */
    record Mode(Reason reason, int streak) {
        static final Mode BASELINE = new Mode(Reason.NONE, 0);

        boolean lowered() {
            return reason != Reason.NONE;
        }

        int substeps(int baseline) {
            return lowered() ? LOW_SUBSTEPS : baseline;
        }
    }

    /**
     * Pure decision core (no Minecraft/Sable types, so unit-testable). The mode after a window that
     * averaged {@code physMs} of native step per tick with {@code residentCount} sub-levels resident:
     * <ul>
     *   <li>at baseline, {@code count >= HIGH_WATER} lowers at once, and {@link #SLOW_WINDOWS} slow
     *       windows running lower at any length;</li>
     *   <li>lowered, {@link #QUIET_WINDOWS} windows running that are both short
     *       ({@code count <= LOW_WATER}) and quiet restore the baseline;</li>
     *   <li>anything else holds.</li>
     * </ul>
     * If {@code baseline <= LOW_SUBSTEPS} there is nothing to reduce.
     */
    static Mode next(Mode mode, int residentCount, double physMs, int baseline) {
        if (baseline <= LOW_SUBSTEPS) return Mode.BASELINE;
        if (mode.lowered()) {
            boolean quiet = residentCount <= LOW_WATER && physMs <= QUIET_MS;
            int streak = quiet ? mode.streak() + 1 : 0;
            return streak >= QUIET_WINDOWS ? Mode.BASELINE : new Mode(mode.reason(), streak);
        }
        if (residentCount >= HIGH_WATER) return new Mode(Reason.LENGTH, 0);
        int streak = physMs >= SLOW_MS ? mode.streak() + 1 : 0;
        return streak >= SLOW_WINDOWS ? new Mode(Reason.TIME, 0) : new Mode(Reason.NONE, streak);
    }

    /**
     * The spell at baseline a level gets when a ragdoll appears: the ragdoll parts already {@code seen},
     * and the ticks left, 0 when none is running.
     */
    record Landing(Set<UUID> seen, int ticksLeft) {
        static final Landing NONE = new Landing(Set.of(), 0);

        boolean running() {
            return ticksLeft > 0;
        }

        /** The spell a tick later, with {@code parts} in the level: a part not seen before starts it afresh. */
        Landing next(Set<UUID> parts) {
            boolean fresh = !seen.containsAll(parts);
            return new Landing(Set.copyOf(parts), fresh ? LANDING_TICKS : Math.max(0, ticksLeft - 1));
        }
    }

    /** The substeps to run: the {@code baseline} while a ragdoll lands, else what {@code mode} asks for. */
    static int desired(Mode mode, Landing landing, int baseline) {
        return landing.running() ? baseline : mode.substeps(baseline);
    }

    /**
     * Give a lowered {@code level} its baseline while a new ragdoll lands, and take it away again after.
     * Called every tick; looks for ragdolls only while the level is lowered or a landing is running.
     */
    public static void tickLanding(ServerLevel level) {
        if (!ENABLED) return;
        ResourceKey<Level> key = level.dimension();
        Mode mode = MODE_BY_LEVEL.get(key);
        Integer baseline = BASELINE_BY_LEVEL.get(key);
        if (mode == null || baseline == null) return;
        Landing before = LANDING_BY_LEVEL.getOrDefault(key, Landing.NONE);
        if (!mode.lowered() && !before.running()) return;

        Landing landing = before.next(RagdollBridge.ragdollParts(level));
        LANDING_BY_LEVEL.put(key, landing);
        lastLandingTicks = landing.ticksLeft();
        SubLevelPhysicsSystem system = SubLevelPhysicsSystem.get(level);
        PhysicsConfigData config = system == null ? null : system.getConfig();
        int desired = desired(mode, landing, baseline);
        if (config == null || config.substepsPerTick == desired) return;
        JITTER_LOGGER.debug("[substep-tuner] dim={} ragdoll {} reason={} baseline={} {}->{}", key.location(),
            landing.running() ? "landing" : "landed", mode.reason(), baseline, config.substepsPerTick, desired);
        config.substepsPerTick = desired;
        lastSubsteps = desired;
    }

    /**
     * Reconcile {@code level}'s Sable {@code substepsPerTick} against its current
     * resident sub-level count and {@code physMs}, the mean native step time per tick over the
     * window just ended (the caller drains {@link PhysicsStepTimer}; this never does). Idempotent
     * and self-healing (re-applies if Sable resets the field); a no-op when the level has no Sable physics system yet.
     * Called on a modest cadence from {@code TrainTickEvents} only for levels that
     * currently hold trains, so it never touches unrelated dimensions.
     */
    public static void reconcile(ServerLevel level, int residentCount, double physMs) {
        lastResidents = residentCount;
        lastPhysMs = physMs;
        if (!ENABLED) {
            restoreIfTuned(level);
            lastSubsteps = currentSubsteps(level);
            lastReason = Reason.NONE;
            return;
        }
        SubLevelPhysicsSystem system = SubLevelPhysicsSystem.get(level);
        if (system == null) return;
        PhysicsConfigData config = system.getConfig();
        if (config == null) return;
        lastSubsteps = config.substepsPerTick;

        ResourceKey<Level> key = level.dimension();
        Integer baseline = BASELINE_BY_LEVEL.get(key);
        if (baseline == null) {
            // Capture only a sane baseline (Sable's default is 2). A not-yet-
            // initialised or already-1 field gives us nothing to reduce; skip and
            // retry next cadence rather than record a garbage baseline.
            if (config.substepsPerTick <= LOW_SUBSTEPS) return;
            baseline = config.substepsPerTick;
            BASELINE_BY_LEVEL.put(key, baseline);
        }

        int current = config.substepsPerTick;
        Mode mode = next(MODE_BY_LEVEL.getOrDefault(key, Mode.BASELINE), residentCount, physMs, baseline);
        MODE_BY_LEVEL.put(key, mode);
        lastReason = mode.reason();
        int desired = desired(mode, LANDING_BY_LEVEL.getOrDefault(key, Landing.NONE), baseline);
        if (desired == current) return;

        config.substepsPerTick = desired; // read live by tickPipelinePhysics; effective next tick
        lastSubsteps = desired;
        JITTER_LOGGER.debug("[substep-tuner] dim={} residents={} physMs={} reason={} baseline={} {}->{}",
            key.location(), residentCount, String.format(Locale.ROOT, "%.2f", physMs), mode.reason(),
            baseline, current, desired);
    }

    /**
     * Forget {@code level}'s mode, streaks included, and restore its captured baseline
     * substeps if we had lowered it — for the switched-off path and for the no-trains path, so a
     * level we tuned returns to full fidelity when its train despawns.
     */
    public static void restoreIfTuned(ServerLevel level) {
        ResourceKey<Level> key = level.dimension();
        Mode mode = MODE_BY_LEVEL.remove(key);
        LANDING_BY_LEVEL.remove(key);
        lastLandingTicks = 0;
        if (mode == null || !mode.lowered()) return;
        SubLevelPhysicsSystem system = SubLevelPhysicsSystem.get(level);
        if (system == null) return;
        PhysicsConfigData config = system.getConfig();
        Integer baseline = BASELINE_BY_LEVEL.get(key);
        if (config == null || baseline == null || config.substepsPerTick == baseline) return;
        int prev = config.substepsPerTick;
        config.substepsPerTick = baseline;
        JITTER_LOGGER.debug("[substep-tuner] dim={} tuner off or train gone — restore {}->{}",
            key.location(), prev, baseline);
    }

    /** A later world must not inherit this one's baseline or mode (single player keeps the JVM). */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        reset();
    }

    private static void reset() {
        BASELINE_BY_LEVEL.clear();
        MODE_BY_LEVEL.clear();
        LANDING_BY_LEVEL.clear();
        lastLandingTicks = 0;
        lastReason = Reason.NONE;
    }

    /**
     * The level's live Sable {@code substepsPerTick} — what {@code tickPipelinePhysics} will run
     * next tick — or {@code -1} when the level has no physics system / config yet. Read by the
     * {@code [mspt]} line so the A/B can be checked from the log.
     */
    public static int currentSubsteps(ServerLevel level) {
        SubLevelPhysicsSystem system = SubLevelPhysicsSystem.get(level);
        if (system == null) return -1;
        PhysicsConfigData config = system.getConfig();
        return config == null ? -1 : config.substepsPerTick;
    }

    /** Snapshot from the last {@link #reconcile} — for {@code /dungeontrain debug substep-tuner status}. */
    public static int lastResidents() { return lastResidents; }
    public static int lastSubsteps() { return lastSubsteps; }
    public static double lastPhysMs() { return lastPhysMs; }
    public static Reason lastReason() { return lastReason; }
    /** Ticks left of the last ragdoll landing spell; 0 when none is running. */
    public static int lastLandingTicks() { return lastLandingTicks; }
}
