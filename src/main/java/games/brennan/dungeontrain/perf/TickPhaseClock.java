package games.brennan.dungeontrain.perf;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.LongSupplier;

/**
 * Splits every server tick into named phases, so a slow {@code [mspt]} window says where its time
 * went. A sweep of 262 player bug reports (2026-12-09) found players at 65-70 ms ticks with about
 * 16 ms in physics and 5 ms in DT's own timers: some 45 ms a tick sat in no timer at all (entity
 * ticking, block entities, chunk ticking, the 50-odd {@code LevelTickEvent} handlers, connections).
 *
 * <p><b>One clock, one current phase.</b> A marker adds the time since the previous marker to the
 * phase that was running and switches to the next, so the phases partition the tick with no gaps
 * and no double counting. Work nested inside a phase (Sable's native step, a synchronous chunk
 * wait) is {@link #push pushed} and {@link #pop popped}, which takes it out of its parent. The
 * markers are mixin probes at the profiler labels vanilla already carries
 * ({@code ServerLevelTickPhasesMixin}, {@code MinecraftServerTickPhasesMixin},
 * {@code ServerChunkCacheTickPhasesMixin}).</p>
 *
 * <p><b>Windows are whole ticks.</b> Totals are committed at the end of each tick and
 * {@link #drain} reads only committed totals, so a window drained in tick T covers exactly the
 * completed ticks before it: the same ticks the server's own tick-time ring holds, which is what
 * lets the phases be summed against {@code tickMs=}.</p>
 *
 * <p>Level phases are kept per level; server phases (connections, autosave) once. Server thread
 * only, apart from the {@link #ENABLED} switch. Cost: one {@code nanoTime} and an array add per
 * marker, about twenty markers per level per tick.</p>
 */
public final class TickPhaseClock {

    /** {@code /dungeontrain debug ticktimers <on|off>}: off stops the clock at the next tick. */
    public static volatile boolean ENABLED = true;

    /** {@code /dungeontrain debug ticktimers all}: write {@code [mspt.phases]} every window, not only slow ones. */
    public static volatile boolean LOG_EVERY_WINDOW = false;

    /** A slice of the tick. {@code level} phases are charged to the level being ticked. */
    public enum Phase {
        /** {@code ServerTickEvent.Pre} handlers, tick-rate manager, command functions. */
        SRV_PRE("srvPre", false),
        /** Between and after levels: status refresh, the gui refresh and send-chunks tail. */
        SRV_OTHER("srvOther", false),
        CONN("conn", false),
        PLAYERS("players", false),
        /** The autosave, when one lands in the tick. */
        SAVE("save", false),
        /** {@code LevelTickEvent.Pre} handlers, every mod's. */
        EV_PRE("evPre", true),
        /** World border, weather, sleep, time, raids. */
        WORLD("world", true),
        /** Scheduled block and fluid ticks. */
        PENDING("pending", true),
        /** Chunk tickets: purge and distance-manager updates. */
        CHUNK_TICKETS("chunkTickets", true),
        /** Mob spawning, random ticks, chunk broadcasts, entity tracking: split by {@link ChunkPart}. */
        CHUNK_TICK("chunkTick", true),
        CHUNK_UNLOAD("chunkUnload", true),
        BLOCK_EVENTS("blockEvents", true),
        ENTITIES("ent", true),
        BLOCK_ENTITIES("be", true),
        ENTITY_MGMT("entityMgmt", true),
        /** {@code LevelTickEvent.Post} handlers, every mod's ({@code TrainTickEvents} included). */
        EV_POST("evPost", true),
        /** Sable's native physics step, wherever in the tick it runs. */
        PHYS("phys", true),
        /** The server thread blocked on a synchronous chunk load. */
        CHUNK_WAIT("chunkWait", true);

        private final String label;
        private final boolean level;

        Phase(String label, boolean level) {
            this.label = label;
            this.level = level;
        }

        /** The field name this phase prints under. */
        public String label() {
            return label;
        }

        /** Whether the phase is normally charged to a level rather than to the server. */
        public boolean isLevel() {
            return level;
        }
    }

    /** Entity-tick time by who was ticking: a breakdown of {@link Phase#ENTITIES}, not extra time. */
    public enum EntityGroup { PLAYERS, CARRIAGE, WORLD }

    /** A slice of {@link Phase#CHUNK_TICK}: the parts add up to it, and are not extra time. */
    public enum ChunkPart {
        /** Listing the loaded chunks. */
        FILTER("ctFilter"),
        /** Counting every entity against the mob caps. */
        COUNT("ctCount"),
        /** {@code NaturalSpawner.spawnForChunk}, spawn guards included. */
        SPAWN("ctSpawn"),
        /** {@code ServerLevel.tickChunk}: random ticks, ice and snow, lightning. */
        BLOCKS("ctBlocks"),
        /** Phantoms, patrols, cats, wandering traders. */
        CUSTOM("ctCustom"),
        /** Sending changed blocks to clients. */
        BROADCAST("ctBroadcast"),
        /** {@code ChunkMap.tick()}: who sees which entity, and their movement packets. */
        TRACK("ctTrack"),
        /** The rest: shuffling, and asking per chunk whether a player is near enough. */
        REST("ctRest");

        private final String label;

        ChunkPart(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private static final int PHASES = Phase.values().length;
    private static final int CHUNK_PARTS_AT = PHASES + EntityGroup.values().length;
    private static final int SLOTS = CHUNK_PARTS_AT + ChunkPart.values().length;

    private static final TickPhaseClock INSTANCE = new TickPhaseClock(System::nanoTime);

    /** Live, committed and last-drained totals for one level (or for the server). */
    private static final class Totals {
        final long[] live = new long[SLOTS];
        final long[] committed = new long[SLOTS];
        final long[] drained = new long[SLOTS];
        long drainedAtTick;
        /** A second baseline, for {@link #drainOthers}: reading a level from another level's window leaves its own alone. */
        final long[] drainedByOthers = new long[SLOTS];
    }

    /** What one other level cost per tick over a window: its whole tick, and the Sable step inside it. */
    public record OtherLevel(Object level, long totalNanos, long physNanos) {}

    /** One drained window: nanoseconds per phase for a level and for the server, over {@code ticks} ticks. */
    public record Window(long[] level, long[] server, long ticks) {

        /** Mean ms per tick the level spent in {@code phase}. */
        public double levelMs(Phase phase) {
            return perTickMs(level[phase.ordinal()]);
        }

        /** Mean ms per tick the server spent in {@code phase} outside any level. */
        public double serverMs(Phase phase) {
            return perTickMs(server[phase.ordinal()]);
        }

        /** Mean ms per tick in {@code phase}, level and server together. */
        public double ms(Phase phase) {
            return perTickMs(level[phase.ordinal()] + server[phase.ordinal()]);
        }

        /** Mean ms per tick of entity ticking spent on {@code group}. */
        public double entityMs(EntityGroup group) {
            return perTickMs(level[PHASES + group.ordinal()]);
        }

        /** Mean ms per tick of chunk ticking spent in {@code part}. */
        public double chunkPartMs(ChunkPart part) {
            return perTickMs(level[CHUNK_PARTS_AT + part.ordinal()]);
        }

        /** Mean ms per tick over every phase: all the time the clock saw. */
        public double totalMs() {
            long sum = 0;
            for (int i = 0; i < PHASES; i++) sum += level[i] + server[i];
            return perTickMs(sum);
        }

        private double perTickMs(long nanos) {
            return ticks <= 0 ? 0.0 : nanos / 1_000_000.0 / ticks;
        }
    }

    private final LongSupplier nanos;
    private final Totals server = new Totals();
    private final Map<Object, Totals> levels = new WeakHashMap<>();

    /** The totals being charged; {@code null} while the clock is stopped (between ticks, or off). */
    private Totals current;
    private Totals currentLevel;
    private Phase phase;
    /** Which slice of {@link Phase#CHUNK_TICK} is running; kept across nested work, read only in that phase. */
    private ChunkPart chunkPart = ChunkPart.REST;
    private long since;
    private Thread owner;
    private long committedTicks;

    /** Package-private so a test can drive it with its own clock. */
    TickPhaseClock(LongSupplier nanos) {
        this.nanos = nanos;
    }

    // ---- static facade the mixins call ----

    public static void tickStart() { INSTANCE.start(); }
    public static void tickEnd() { INSTANCE.end(); }
    public static void enterLevel(Object level) { INSTANCE.enter(level); }
    public static void exitLevel() { INSTANCE.exit(); }
    public static void mark(Phase next) { INSTANCE.switchTo(next); }
    public static void markChunk(Phase next) { INSTANCE.switchChunk(next); }
    public static void markChunkPart(ChunkPart next) { INSTANCE.switchChunkPart(next); }
    public static Phase push(Phase nested) { return INSTANCE.pushPhase(nested); }
    public static void pop(Phase previous) { INSTANCE.popPhase(previous); }
    public static long entityNanosNow() { return INSTANCE.phaseNanosNow(Phase.ENTITIES); }
    public static void addEntityNanos(EntityGroup group, long n) { INSTANCE.addEntity(group, n); }
    public static Window drain(Object level) { return INSTANCE.drainWindow(level); }
    public static java.util.List<OtherLevel> drainOthers(Object level) { return INSTANCE.drainOtherLevels(level); }

    // ---- the clock ----

    void start() {
        if (!ENABLED) {
            current = null;
            return;
        }
        owner = Thread.currentThread();
        current = server;
        currentLevel = null;
        phase = Phase.SRV_PRE;
        since = nanos.getAsLong();
    }

    /** Close the tick: charge the running phase, stop the clock and commit every total. */
    void end() {
        if (current == null) return;
        charge();
        current = null;
        currentLevel = null;
        System.arraycopy(server.live, 0, server.committed, 0, SLOTS);
        for (Totals t : levels.values()) System.arraycopy(t.live, 0, t.committed, 0, SLOTS);
        committedTicks++;
    }

    void enter(Object level) {
        if (current == null) return;
        charge();
        currentLevel = levels.computeIfAbsent(level, k -> {
            Totals t = new Totals();
            t.drainedAtTick = committedTicks;
            return t;
        });
        current = currentLevel;
        phase = Phase.EV_PRE;
    }

    void exit() {
        if (current == null) return;
        charge();
        current = server;
        currentLevel = null;
        phase = Phase.SRV_OTHER;
    }

    void switchTo(Phase next) {
        if (current == null) return;
        charge();
        phase = next;
    }

    /**
     * A marker inside {@code ServerChunkCache.tick}, which also runs outside the level tick (saves,
     * spawn preparation): it only counts when the level tick has already entered its chunk phase.
     */
    void switchChunk(Phase next) {
        if (current == null) return;
        if (phase != Phase.CHUNK_TICKETS && phase != Phase.CHUNK_TICK && phase != Phase.CHUNK_UNLOAD) return;
        switchTo(next);
        chunkPart = ChunkPart.REST;
    }

    /** A marker inside chunk ticking; ignored anywhere else, like {@link #switchChunk}. */
    void switchChunkPart(ChunkPart next) {
        if (current == null || phase != Phase.CHUNK_TICK) return;
        charge();
        chunkPart = next;
    }

    /** Enter nested work; returns what to hand back to {@link #pop}, or {@code null} if the clock is not running here. */
    Phase pushPhase(Phase nested) {
        if (current == null || Thread.currentThread() != owner) return null;
        Phase previous = phase;
        switchTo(nested);
        return previous;
    }

    void popPhase(Phase previous) {
        if (previous == null || current == null) return;
        switchTo(previous);
    }

    /** Time charged to {@code p} for the current totals so far, the running stretch included. */
    long phaseNanosNow(Phase p) {
        if (current == null) return 0;
        long n = current.live[p.ordinal()];
        return phase == p ? n + (nanos.getAsLong() - since) : n;
    }

    void addEntity(EntityGroup group, long n) {
        if (currentLevel == null || n <= 0) return;
        currentLevel.live[PHASES + group.ordinal()] += n;
    }

    Window drainWindow(Object level) {
        Totals t = levels.get(level);
        long[] levelDelta = new long[SLOTS];
        long ticks = 0;
        if (t != null) {
            delta(t, levelDelta);
            ticks = committedTicks - t.drainedAtTick;
            t.drainedAtTick = committedTicks;
        }
        long[] serverDelta = new long[SLOTS];
        delta(server, serverDelta);
        return new Window(levelDelta, serverDelta, ticks);
    }

    /**
     * Every level but {@code level}: committed time since the last call, whole tick and physics.
     * Keeps its own baseline, so a level that logs its own window still gets a full one.
     */
    java.util.List<OtherLevel> drainOtherLevels(Object level) {
        java.util.List<OtherLevel> out = new java.util.ArrayList<>(levels.size());
        for (Map.Entry<Object, Totals> e : levels.entrySet()) {
            Object key = e.getKey();
            if (key == null || key == level) continue;
            Totals t = e.getValue();
            long total = 0;
            for (int i = 0; i < PHASES; i++) total += t.committed[i] - t.drainedByOthers[i];
            long phys = t.committed[Phase.PHYS.ordinal()] - t.drainedByOthers[Phase.PHYS.ordinal()];
            System.arraycopy(t.committed, 0, t.drainedByOthers, 0, SLOTS);
            out.add(new OtherLevel(key, total, phys));
        }
        return out;
    }

    private static void delta(Totals t, long[] out) {
        for (int i = 0; i < SLOTS; i++) {
            out[i] = t.committed[i] - t.drained[i];
            t.drained[i] = t.committed[i];
        }
    }

    private void charge() {
        long now = nanos.getAsLong();
        current.live[phase.ordinal()] += now - since;
        if (phase == Phase.CHUNK_TICK) current.live[CHUNK_PARTS_AT + chunkPart.ordinal()] += now - since;
        since = now;
    }
}
