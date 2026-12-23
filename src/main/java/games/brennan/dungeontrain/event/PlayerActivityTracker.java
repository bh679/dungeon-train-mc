package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.AdvancementProfiles;
import games.brennan.dungeontrain.advancement.ProgressCreditingGrants;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.net.ActivityStatePacket;
import games.brennan.dungeontrain.net.ClientInputPacket;
import games.brennan.dungeontrain.player.PlayerRunState;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Is this player actually playing, and are they getting anywhere? Server-side gate for the two
 * time-on-train counters, which should measure play rather than wall-clock presence:
 * {@link games.brennan.dungeontrain.advancement.GlobalPlayerStats#addTrainTicks} (lifetime) and
 * {@link PlayerRunState#addTrainTimeTicks} (this life), both in {@link BoardingProgressEvents}.
 * Train time is the only clock the game keeps — every player-facing "time" figure reads it.
 *
 * <p>Four triggers stop it:</p>
 * <ul>
 *   <li>Mouse has not moved or clicked for {@link #LOOK_IDLE_TICKS} (30 s)</li>
 *   <li>No <em>non-look</em> input for {@link #INPUT_IDLE_TICKS} (5 min)</li>
 *   <li>Pause screen open ({@link games.brennan.dungeontrain.net.PlayerPausedPacket})</li>
 *   <li>Fewer than {@link #MIN_CARRIAGES_PER_WINDOW} carriages traversed in the last
 *       {@link #PROGRESS_WINDOW_TICKS} (10 min) — playing, but not getting anywhere. Standing
 *       anywhere inside a dimensional carriage counts as getting somewhere: the train travels on
 *       with the player inside it, so the rule is satisfied for as long as they are in there (and
 *       for one window after they walk back out)</li>
 * </ul>
 *
 * <p>Looking around deliberately does <em>not</em> refresh the input clock — otherwise the 5-minute
 * rule could never fire, since the 30-second mouse rule would always bite first. The two clocks
 * answer different questions: "is anyone at the keyboard?" and "are they doing anything?"</p>
 *
 * <p><b>Why activity is not measured from position.</b> On a moving train the player's world
 * position changes every tick with nobody at the keyboard — on-train entities are world-space and
 * the Sable sub-level carries them. A position delta cannot tell riding from playing, and neither
 * can vanilla's {@link ServerPlayer#getLastActionTime()}, which movement packets keep resetting.
 * What is left is client-driven and train-independent: look direction, the interaction events
 * subscribed below, a handful of sampled input states, and the carriage index — walking a carriage
 * is proof of keyboard input, and it is the one movement signal the train's own motion cannot
 * fake.</p>
 *
 * <p>One blind spot the server cannot cover on its own: with a screen open the camera stops
 * turning, so sampled yaw sits still however much the mouse moves. The client reports that case
 * directly — see {@link games.brennan.dungeontrain.net.ClientInputPacket}.</p>
 *
 * <p>The first three are also the AFK rule: {@link #isAfk} — paused, mouse idle or input idle —
 * makes {@link games.brennan.dungeontrain.advancement.AfkAdvancementGate} refuse every criterion,
 * and the client's {@code AfkAutoPause} keeps its own, slower clock for opening the pause menu
 * (2 min idle, 5 min with a screen open). {@link Reason#NO_PROGRESS} is <em>not</em> AFK: it is
 * only ever reached once both idle clocks have found the player present, so it describes someone
 * who is playing but off the train or not moving through it — exploring on foot, photographing
 * wildlife — and such a player still earns advancements. One difference from the clocks:
 * a paused player who clicked or typed on their screen in the last {@link #MENU_PRESENCE_MS} is not
 * AFK, provided they are still getting somewhere. Nearly every screen is a pause screen — books,
 * the photo viewer, the pause menu's sliders and Abandon button — and the packet a click there
 * sends is proof someone is at the keyboard. That proof runs out: input more than
 * {@link #MENU_PRESENCE_CAP_GAME_MENU_MS} into the pause menu, or
 * {@link #MENU_PRESENCE_CAP_SCREEN_MS} into any other screen, no longer counts, so a macro on an
 * open screen cannot keep a player present. Train time stops while paused regardless.</p>
 *
 * <p>Two things besides carriages count as getting somewhere ({@link #creditProgress}): earning a
 * displayed advancement criterion and taking a photo with a camera. Either opens a fresh progress
 * window from that tick and refreshes both idle clocks, exactly as walking into the next carriage
 * would — a player doing those is playing, wherever they stand.</p>
 *
 * <p>All state is transient and keyed by UUID — dropped on logout, seeded on login and respawn. A
 * player the tracker has never seen counts as active, so a missed login can only over-count, never
 * silently freeze someone's timers.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PlayerActivityTracker {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** No mouse movement for this many ticks (30 s) and both counters stop. */
    public static final long LOOK_IDLE_TICKS = 600L;

    /** No non-look input for this many ticks (5 min) and both counters stop. */
    public static final long INPUT_IDLE_TICKS = 6000L;

    /**
     * A click or key press on a pause screen within this long (wall clock — game time stands still
     * behind a single-player pause menu) means the player is at the keyboard, for {@link #isAfk}.
     */
    public static final long MENU_PRESENCE_MS = 10_000L;

    /** Screen input stops proving presence this long (2 min) into the pause menu and its settings. */
    public static final long MENU_PRESENCE_CAP_GAME_MENU_MS = 120_000L;

    /** Screen input stops proving presence this long (5 min) into any other screen — books, photos. */
    public static final long MENU_PRESENCE_CAP_SCREEN_MS = 300_000L;

    /** Carriage-progress window (10 min). */
    public static final long PROGRESS_WINDOW_TICKS = 12000L;

    /** Carriages a player must traverse within {@link #PROGRESS_WINDOW_TICKS} to keep banking train time. */
    public static final int MIN_CARRIAGES_PER_WINDOW = 3;

    /** Sampling cadence. Matches {@link BoardingProgressEvents}' boarding scan. */
    private static final int SAMPLE_PERIOD_TICKS = 10;

    /**
     * Minimum look change (degrees, either axis) that counts as mouse movement. Above mouse jitter,
     * far below a deliberate glance.
     */
    private static final float LOOK_EPSILON_DEG = 0.5f;

    /** Why a player's clock is (or is not) running. Precedence order — first match wins. */
    public enum Reason {
        /** Both clocks running. */
        TRACKING,
        /** Client reported its pause screen open. */
        PAUSED,
        /** No mouse movement for {@link #LOOK_IDLE_TICKS}. */
        MOUSE_IDLE,
        /** No non-look input for {@link #INPUT_IDLE_TICKS}. */
        INPUT_IDLE,
        /**
         * Present, but not getting anywhere — off the train or standing in one carriage. Stops train
         * time only: not AFK, since the idle clocks above have already found the player at the keyboard.
         */
        NO_PROGRESS
    }

    /** Sampled input state; a change in any field is non-look input. */
    private record InputState(int hotbarSlot, boolean sneaking, boolean sprinting, boolean swimming,
                              boolean swinging) {
        static InputState of(ServerPlayer player) {
            return new InputState(player.getInventory().selected, player.isShiftKeyDown(),
                player.isSprinting(), player.isSwimming(), player.swinging);
        }
    }

    /** Player → server game time of their last mouse movement. */
    private static final Map<UUID, Long> LAST_LOOK_TICK = new HashMap<>();

    /** Player → server game time of their last non-look input. */
    private static final Map<UUID, Long> LAST_INPUT_TICK = new HashMap<>();

    /** Player → last sampled {@code [yRot, xRot]}, the baseline the next sample is compared against. */
    private static final Map<UUID, float[]> LAST_LOOK = new HashMap<>();

    /** Player → last sampled input state, the baseline for change detection. */
    private static final Map<UUID, InputState> LAST_INPUT_STATE = new HashMap<>();

    /** Player → wall-clock ms of their last click or key press inside a screen. */
    private static final Map<UUID, Long> LAST_MENU_INPUT_MS = new HashMap<>();

    /** Players whose client currently reports a pause screen open. */
    private static final Set<UUID> PAUSED = new HashSet<>();

    /** Player → {@code [tick, pIdx]} samples inside the progress window, oldest first. */
    private static final Map<UUID, Deque<long[]>> CARRIAGE_HISTORY = new HashMap<>();

    /** Player → the tick they first boarded. The progress rule stays silent for one window after it. */
    private static final Map<UUID, Long> FIRST_BOARDED_TICK = new HashMap<>();

    /**
     * Player → the last scan tick they stood inside a dimensional carriage (room body or corridor).
     * A player in there is off every carriage AABB, so {@link #CARRIAGE_HISTORY} sees nothing — this
     * is what keeps the progress rule from freezing them ten minutes in.
     */
    private static final Map<UUID, Long> LAST_ROOM_TICK = new HashMap<>();

    /**
     * Player → the last tick they did something that counts as getting somewhere without a carriage
     * index: earned a hand-driven advancement criterion, or took a photo. Judged on the same window
     * as the carriage samples — see {@link #creditProgress}.
     */
    private static final Map<UUID, Long> LAST_CREDIT_TICK = new HashMap<>();

    /** What last counted as input for a player — named in the resume log line. */
    private static final Map<UUID, String> LAST_TRIGGER = new HashMap<>();

    /** Last reason logged per player. Only transitions are logged, not every scan. */
    private static final Map<UUID, Reason> REPORTED_REASON = new HashMap<>();

    /** Last state pushed to each player's HUD, so the packet only goes out when something changes. */
    private static final Map<UUID, ActivityStatePacket> LAST_SENT = new HashMap<>();

    private PlayerActivityTracker() {}

    // ---------------------------------------------------------------- queries

    /** Which reasons leave time on the train running — only one. */
    public static boolean countsTrain(Reason reason) {
        return reason == Reason.TRACKING;
    }

    /**
     * Which reasons leave building time running: anything but AFK. A builder is not riding, so getting
     * nowhere on the train says nothing about them.
     */
    public static boolean countsBuilding(Reason reason) {
        return !isAfk(reason);
    }

    /**
     * Is a player with this reason AFK? Paused, mouse idle and input idle are. Not getting anywhere
     * is not: {@link #reason} only reaches {@link Reason#NO_PROGRESS} once both idle clocks have
     * found the player present, so it stops train time without calling anyone away.
     */
    public static boolean isAfk(Reason reason) {
        return reason != Reason.TRACKING && reason != Reason.NO_PROGRESS;
    }

    /**
     * Is this player AFK? Gates advancement earning. As {@link #isAfk(Reason)}, except a paused
     * player who is using their screen is present — as long as they are getting somewhere, which
     * the pause outranks in {@link #reason}.
     */
    public static boolean isAfk(ServerPlayer player) {
        return isAfk(player.getUUID(), player.level().getGameTime(), System.currentTimeMillis());
    }

    /** {@link #isAfk(ServerPlayer)} over the recorded state alone, for the tests. */
    static boolean isAfk(UUID uuid, long nowTick, long nowMs) {
        Reason reason = reason(uuid, nowTick);
        if (reason == Reason.PAUSED && menuPresent(LAST_MENU_INPUT_MS.get(uuid), nowMs)) {
            return !hasCarriageProgress(uuid, nowTick);
        }
        return isAfk(reason);
    }

    /**
     * Should this player's time on the train advance? Not while paused, not with the mouse still
     * for 30 s or no non-look input for 5 minutes, and not without forward progress through the
     * train.
     */
    public static boolean isCountingTrain(ServerPlayer player) {
        return countsTrain(reason(player));
    }

    /** Why this player's clock is or is not running, in precedence order. */
    public static Reason reason(ServerPlayer player) {
        return reason(player.getUUID(), player.level().getGameTime());
    }

    /** {@link #reason(ServerPlayer)} over the recorded state alone, for the tests. */
    static Reason reason(UUID uuid, long now) {
        if (PAUSED.contains(uuid)) return Reason.PAUSED;
        Long lastLook = LAST_LOOK_TICK.get(uuid);
        // Never seen (login handler missed, or a fake player): count rather than freeze silently.
        if (lastLook != null && isIdle(lastLook, now, LOOK_IDLE_TICKS)) return Reason.MOUSE_IDLE;
        Long lastInput = LAST_INPUT_TICK.get(uuid);
        if (lastInput != null && isIdle(lastInput, now, INPUT_IDLE_TICKS)) return Reason.INPUT_IDLE;
        if (!hasCarriageProgress(uuid, now)) return Reason.NO_PROGRESS;
        return Reason.TRACKING;
    }

    /**
     * Has this player traversed {@link #MIN_CARRIAGES_PER_WINDOW} carriages within the window?
     * True while the rule cannot yet judge: before they have ever boarded, and for one full window
     * after they first did — otherwise every fresh spawn would start frozen.
     */
    static boolean hasCarriageProgress(UUID uuid, long now) {
        Long firstBoarded = FIRST_BOARDED_TICK.get(uuid);
        if (firstBoarded == null) return true;
        if (now - firstBoarded < PROGRESS_WINDOW_TICKS) return true;
        // Inside a dimensional carriage the train keeps travelling with the player in it, and no
        // carriage index can say so — presence there is the progress. Judged on the same window as
        // the carriage samples, so walking back out to the train does not freeze the clock on the
        // spot either.
        if (roomPresenceInWindow(LAST_ROOM_TICK.get(uuid), now)) return true;
        // Likewise a hand-driven advancement or a camera shot: proof of play, wherever they stand.
        if (roomPresenceInWindow(LAST_CREDIT_TICK.get(uuid), now)) return true;
        Deque<long[]> history = CARRIAGE_HISTORY.get(uuid);
        prune(history, now);
        // No sample in the last window means they are not aboard a carriage at all — off the train
        // entirely, or somewhere that is not a dimensional carriage — which is not progress.
        if (history == null || history.isEmpty()) return false;
        return carriageSpan(history) >= MIN_CARRIAGES_PER_WINDOW;
    }

    // ------------------------------------------------------------ pure rules

    /** Has {@code lastTick} fallen {@code thresholdTicks} or more behind {@code nowTick}? */
    public static boolean isIdle(long lastTick, long nowTick, long thresholdTicks) {
        return nowTick - lastTick >= thresholdTicks;
    }

    /**
     * Did the player click or type on a screen within {@link #MENU_PRESENCE_MS}? {@code null} means
     * not since they logged in.
     */
    public static boolean menuPresent(@Nullable Long lastMenuInputMs, long nowMs) {
        return lastMenuInputMs != null && nowMs - lastMenuInputMs < MENU_PRESENCE_MS;
    }

    /**
     * Does screen input sent {@code pausedForMs} into a pause of this kind still prove the player is
     * there? Not past {@link #MENU_PRESENCE_CAP_GAME_MENU_MS} on the pause menu or
     * {@link #MENU_PRESENCE_CAP_SCREEN_MS} on any other screen, and not at all without a pause —
     * input on an inventory or container is not what this exception is for.
     */
    public static boolean countsAsMenuPresence(byte pauseKind, int pausedForMs) {
        long cap = switch (pauseKind) {
            case ClientInputPacket.PAUSE_GAME_MENU -> MENU_PRESENCE_CAP_GAME_MENU_MS;
            case ClientInputPacket.PAUSE_SCREEN -> MENU_PRESENCE_CAP_SCREEN_MS;
            default -> -1L;
        };
        return pausedForMs >= 0 && pausedForMs <= cap;
    }

    /**
     * Was the player inside a dimensional carriage within the progress window? {@code null} means
     * never — a player who has not been in one is judged on carriages alone.
     */
    public static boolean roomPresenceInWindow(@Nullable Long lastRoomTick, long nowTick) {
        return lastRoomTick != null && nowTick - lastRoomTick <= PROGRESS_WINDOW_TICKS;
    }

    /**
     * Did the look direction move by more than {@code epsilonDeg} on either axis? Yaw is compared
     * on the shortest arc so the 359° → 1° wrap reads as 2°, not 358°.
     */
    public static boolean lookChanged(float prevYaw, float prevPitch,
                                      float yaw, float pitch, float epsilonDeg) {
        float dYaw = Math.abs(Mth.wrapDegrees(yaw - prevYaw));
        float dPitch = Math.abs(pitch - prevPitch);
        return dYaw > epsilonDeg || dPitch > epsilonDeg;
    }

    /**
     * How many carriages the samples span — {@code max − min}. Walking three carriages forward and
     * back again is still three carriages traversed, so the span is the honest measure of "moved
     * through", not the net displacement.
     */
    public static int carriageSpan(Deque<long[]> history) {
        if (history == null || history.isEmpty()) return 0;
        long min = Long.MAX_VALUE;
        long max = Long.MIN_VALUE;
        for (long[] sample : history) {
            min = Math.min(min, sample[1]);
            max = Math.max(max, sample[1]);
        }
        return (int) (max - min);
    }

    /** Drop samples that have aged out of the progress window. */
    private static void prune(Deque<long[]> history, long now) {
        if (history == null) return;
        while (!history.isEmpty() && now - history.peekFirst()[0] > PROGRESS_WINDOW_TICKS) {
            history.removeFirst();
        }
    }

    // ------------------------------------------------------------- recording

    /**
     * Stamp {@code uuid} as having moved the mouse. Called by the sampler below, and by
     * {@link games.brennan.dungeontrain.net.ClientInputPacket} for cursor movement inside an open
     * screen — with a screen up the camera does not turn, so the sampler sees a perfectly still
     * yaw no matter how busy the player is.
     */
    public static void markLook(UUID uuid, long nowTick) {
        LAST_LOOK_TICK.put(uuid, nowTick);
    }

    /**
     * Stamp {@code uuid} as having clicked or typed inside a screen, from
     * {@link games.brennan.dungeontrain.net.ClientInputPacket}. Feeds {@link #isAfk}'s exception
     * for a player using their pause screen.
     */
    public static void markMenuInput(UUID uuid, long nowMs) {
        LAST_MENU_INPUT_MS.put(uuid, nowMs);
    }

    /** Stamp {@code uuid} as having provided non-look input, crediting {@code trigger}. */
    public static void markInput(UUID uuid, long nowTick, String trigger) {
        LAST_INPUT_TICK.put(uuid, nowTick);
        LAST_TRIGGER.put(uuid, trigger);
    }

    /**
     * Note which carriage a player is standing in, from {@link BoardingProgressEvents}' scan. A
     * change of carriage is also non-look input — the train cannot walk them into the next carriage.
     */
    public static void recordCarriage(UUID uuid, int pIdx, long nowTick) {
        FIRST_BOARDED_TICK.putIfAbsent(uuid, nowTick);
        Deque<long[]> history = CARRIAGE_HISTORY.computeIfAbsent(uuid, k -> new ArrayDeque<>());
        long[] previous = history.peekLast();
        if (previous != null && previous[1] != pIdx) {
            markInput(uuid, nowTick, "walked to carriage " + pIdx);
        }
        history.addLast(new long[] { nowTick, pIdx });
        prune(history, nowTick);
    }

    /**
     * Note that a player is standing inside a dimensional carriage, from
     * {@link BoardingProgressEvents}' scan. Arriving there is non-look input for the same reason a
     * change of carriage is — the train cannot walk them through a portal — but only the arrival:
     * a run of consecutive scans in the same room is presence, not input, and the idle clocks must
     * still be able to stop it.
     */
    public static void recordPortalRoom(UUID uuid, long nowTick) {
        FIRST_BOARDED_TICK.putIfAbsent(uuid, nowTick);
        Long previous = LAST_ROOM_TICK.put(uuid, nowTick);
        if (previous == null || nowTick - previous > SAMPLE_PERIOD_TICKS) {
            markInput(uuid, nowTick, "entered dimensional carriage");
        }
    }

    /**
     * The player did something that proves play without a carriage index — earned a hand-driven
     * advancement criterion ({@link #onAdvancementProgress}) or took a photo with a camera
     * ({@code PhotoAdvancementEvents}). Opens a fresh progress window from this tick, as walking
     * into the next carriage would, and refreshes both idle clocks. Not for passive grants: a
     * train-time, distance or band threshold firing proves nothing about who is at the keyboard —
     * {@link games.brennan.dungeontrain.advancement.ProgressCreditingGrants} draws that line.
     */
    public static void creditProgress(UUID uuid, long nowTick, String trigger) {
        LAST_CREDIT_TICK.put(uuid, nowTick);
        markLook(uuid, nowTick);
        markInput(uuid, nowTick, trigger);
    }

    /** {@link #creditProgress(UUID, long, String)} for a server player, at the current tick. */
    public static void creditProgress(ServerPlayer player, String trigger) {
        creditProgress(player.getUUID(), player.level().getGameTime(), trigger);
    }

    /**
     * Record the client's pause state. Un-pausing counts as input — the player is back at the
     * keyboard whether or not they move next tick.
     */
    public static void setPaused(ServerPlayer player, boolean paused) {
        UUID uuid = player.getUUID();
        if (paused) {
            PAUSED.add(uuid);
        } else {
            PAUSED.remove(uuid);
            long now = player.level().getGameTime();
            markLook(uuid, now);
            markInput(uuid, now, "un-paused");
        }
    }

    /**
     * Game time of this player's last sign of presence on either clock — a look change or any other
     * input — or {@code -1} if the tracker has not seen them. Read by {@code AfkRewind} to measure how
     * far the train carried an idle player.
     */
    public static long lastPresenceTick(UUID uuid) {
        Long look = LAST_LOOK_TICK.get(uuid);
        Long input = LAST_INPUT_TICK.get(uuid);
        if (look == null && input == null) return -1L;
        return Math.max(look == null ? Long.MIN_VALUE : look, input == null ? Long.MIN_VALUE : input);
    }

    /** Does this player's client report a pause screen open? */
    public static boolean isPaused(UUID uuid) {
        return PAUSED.contains(uuid);
    }

    // ----------------------------------------------------------------- scans

    /**
     * Per-scan sampling: look direction (the 30-second clock), input state (the 5-minute clock),
     * then the transition log and the HUD push.
     */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long now = server.overworld().getGameTime();
        if (now % SAMPLE_PERIOD_TICKS != 0L) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID uuid = player.getUUID();

            float yaw = player.getYRot();
            float pitch = player.getXRot();
            float[] previousLook = LAST_LOOK.get(uuid);
            if (previousLook == null
                    || lookChanged(previousLook[0], previousLook[1], yaw, pitch, LOOK_EPSILON_DEG)) {
                markLook(uuid, now);
            }
            LAST_LOOK.put(uuid, new float[] { yaw, pitch });

            InputState input = InputState.of(player);
            InputState previousInput = LAST_INPUT_STATE.put(uuid, input);
            if (previousInput != null && !previousInput.equals(input)) {
                markInput(uuid, now, "movement / held keys");
            }

            reportTransition(player, now);
            recordLifeStats(player);
            pushState(player, now);
        }
    }

    /**
     * Log the moment a player's clock stops and the moment it starts again — nothing in between.
     * On a dedicated server this is the only visibility; the dev HUD covers the client case.
     */
    private static void reportTransition(ServerPlayer player, long now) {
        UUID uuid = player.getUUID();
        Reason reason = reason(player);
        Reason previous = REPORTED_REASON.put(uuid, reason);
        if (previous == reason) return;
        // First observation of a player is a baseline, not a transition — nothing "resumed".
        if (previous == null) return;
        if (reason == Reason.TRACKING) {
            LOGGER.info("[DungeonTrain] Activity: {} RESUMED counting at tick {} (was {}, trigger: {})",
                player.getName().getString(), now, previous,
                LAST_TRIGGER.getOrDefault(uuid, "look"));
        } else {
            player.getData(ModDataAttachments.AFK_LIFE_STATS.get()).addStop(reason);
            LOGGER.info("[DungeonTrain] Activity: {} STOPPED counting at tick {} — {}{}",
                player.getName().getString(), now, reason,
                reason == Reason.NO_PROGRESS
                    ? " (" + carriageSpan(CARRIAGE_HISTORY.get(uuid)) + "/"
                        + MIN_CARRIAGES_PER_WINDOW + " carriages)"
                    : "");
        }
    }

    /**
     * Add this scan's {@link #SAMPLE_PERIOD_TICKS} to the life's stopped time for the current reason,
     * noting whether a container menu was open — the run summary reports both at death.
     */
    private static void recordLifeStats(ServerPlayer player) {
        Reason reason = reason(player);
        if (countsTrain(reason)) return;
        boolean inContainer = player.containerMenu != player.inventoryMenu;
        player.getData(ModDataAttachments.AFK_LIFE_STATS.get())
            .addStopped(reason, SAMPLE_PERIOD_TICKS, inContainer);
    }

    /**
     * The client's pause menu opened on its own ({@code AfkAutoPause}), in the world or over a screen.
     * Counted for the run summary; the pause itself arrives as an ordinary {@link #setPaused}.
     */
    public static void recordAutoPause(ServerPlayer player, boolean overScreen) {
        player.getData(ModDataAttachments.AFK_LIFE_STATS.get()).addAutoPause(overScreen);
    }

    /** Push the dev-HUD read-out, but only when something on it would look different. */
    private static void pushState(ServerPlayer player, long now) {
        UUID uuid = player.getUUID();
        Reason reason = reason(player);
        long stoppedSeconds = switch (reason) {
            case MOUSE_IDLE -> (now - LAST_LOOK_TICK.getOrDefault(uuid, now)) / 20L;
            case INPUT_IDLE -> (now - LAST_INPUT_TICK.getOrDefault(uuid, now)) / 20L;
            default -> 0L;
        };
        PlayerRunState run = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get());
        ActivityStatePacket packet = new ActivityStatePacket(
            reason == Reason.TRACKING,
            reason.ordinal(),
            (int) Math.min(Integer.MAX_VALUE, stoppedSeconds),
            carriageSpan(CARRIAGE_HISTORY.get(uuid)),
            run.trainTimeTicks());
        if (packet.equals(LAST_SENT.get(uuid))) return;
        LAST_SENT.put(uuid, packet);
        PacketDistributor.sendToPlayer(player, packet);
    }

    // ---------------------------------------------------------- input events

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        mark(event.getEntity(), "use item");
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        mark(event.getEntity(), "use block");
    }

    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        mark(event.getEntity(), "hit block");
    }

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        mark(event.getEntity(), "attack");
    }

    @SubscribeEvent
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        mark(event.getEntity(), "container");
    }

    @SubscribeEvent
    public static void onChat(ServerChatEvent event) {
        mark(event.getPlayer(), "chat");
    }

    /**
     * A criterion was granted. One the player's own hands earned counts as getting somewhere; the
     * login replay and passive thresholds do not — see {@link ProgressCreditingGrants}.
     */
    @SubscribeEvent
    public static void onAdvancementProgress(AdvancementEvent.AdvancementProgressEvent event) {
        if (event.getProgressType() != AdvancementEvent.AdvancementProgressEvent.ProgressType.GRANT) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (AdvancementProfiles.isReplaying()) return;
        if (!ProgressCreditingGrants.proves(event.getAdvancement(), event.getCriterionName())) return;
        creditProgress(player, "earned " + event.getAdvancement().id().getPath());
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        seed(event.getEntity(), "login");
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        seed(event.getEntity(), "respawn");
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID uuid = event.getEntity().getUUID();
        LAST_LOOK_TICK.remove(uuid);
        LAST_INPUT_TICK.remove(uuid);
        LAST_LOOK.remove(uuid);
        LAST_INPUT_STATE.remove(uuid);
        CARRIAGE_HISTORY.remove(uuid);
        FIRST_BOARDED_TICK.remove(uuid);
        LAST_ROOM_TICK.remove(uuid);
        LAST_CREDIT_TICK.remove(uuid);
        LAST_TRIGGER.remove(uuid);
        LAST_MENU_INPUT_MS.remove(uuid);
        REPORTED_REASON.remove(uuid);
        LAST_SENT.remove(uuid);
        PAUSED.remove(uuid);
    }

    /**
     * Stamp a server player as having provided input. No-op off the server. It counts for the mouse
     * clock as well: every event routed here is a click, chat aside, and a player holding a steady
     * aim for a shot or a swing has a hand on the mouse whether or not the view moved.
     */
    private static void mark(net.minecraft.world.entity.player.Player player, String trigger) {
        if (!(player instanceof ServerPlayer serverPlayer)) return;
        long now = serverPlayer.level().getGameTime();
        markLook(serverPlayer.getUUID(), now);
        markInput(serverPlayer.getUUID(), now, trigger);
    }

    /** Start both clocks fresh — a player who just arrived is at the keyboard. */
    private static void seed(net.minecraft.world.entity.player.Player player, String trigger) {
        if (!(player instanceof ServerPlayer serverPlayer)) return;
        UUID uuid = serverPlayer.getUUID();
        long now = serverPlayer.level().getGameTime();
        markLook(uuid, now);
        markInput(uuid, now, trigger);
    }
}
