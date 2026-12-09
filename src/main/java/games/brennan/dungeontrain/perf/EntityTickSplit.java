package games.brennan.dungeontrain.perf;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Function;

/**
 * Who the entity-tick time went to: players, mobs aboard a carriage, or everything else in the
 * world, and which entity types cost the most. The {@code [mspt]} line already counted entities
 * ({@code entities=} / {@code onCarriages=}); a count cannot say whether 400 item entities or 40
 * pathfinding mobs made the tick slow.
 *
 * <p>Fed once per ticked entity by {@code ServerLevelTickPhasesMixin}, with the time
 * {@link TickPhaseClock} charged to the entity phase while that entity ticked (so a chunk wait or
 * a physics step inside it is not counted twice). "Aboard" is the test
 * {@link ServerLoadSampler#insideAny} already makes for {@code onCarriages=}, against the boxes
 * {@code TrainTickEvents} hands over each tick; boxes older than {@link #BOX_MAX_AGE_TICKS} are
 * ignored, so a level whose train has gone stops counting anything as aboard.</p>
 *
 * <p>Server thread only. Per entity: two clock reads, a box test and one map add.</p>
 */
public final class EntityTickSplit {

    /** Boxes this many game ticks old no longer describe where the train is. */
    static final long BOX_MAX_AGE_TICKS = 2;
    private static final double[] NO_BOXES = new double[0];

    private static final class LevelSplit {
        double[] boxes = NO_BOXES;
        long boxesAt = Long.MIN_VALUE;
        final Map<Object, long[]> byType = new IdentityHashMap<>();
    }

    private static final Map<Object, LevelSplit> LEVELS = new WeakHashMap<>();
    private static LevelSplit current;
    private static double[] currentBoxes = NO_BOXES;

    private EntityTickSplit() {}

    /** The resident carriages' boxes for {@code level} as of {@code gameTime} (see {@link ServerLoadSampler#carriageBoxes}). */
    public static void setCarriageBoxes(Object level, double[] boxes, long gameTime) {
        LevelSplit split = LEVELS.computeIfAbsent(level, k -> new LevelSplit());
        split.boxes = boxes == null ? NO_BOXES : boxes;
        split.boxesAt = gameTime;
    }

    /** Called as {@code level}'s entity phase starts. */
    public static void begin(Object level, long gameTime) {
        current = LEVELS.computeIfAbsent(level, k -> new LevelSplit());
        currentBoxes = gameTime - current.boxesAt <= BOX_MAX_AGE_TICKS ? current.boxes : NO_BOXES;
    }

    /** One entity's tick: its type key, whether it is a player, where it is, and what it cost. */
    public static void record(Object type, boolean player, double x, double y, double z, long nanos) {
        LevelSplit split = current;
        if (split == null || nanos <= 0) return;
        TickPhaseClock.EntityGroup group = player ? TickPhaseClock.EntityGroup.PLAYERS
            : ServerLoadSampler.insideAny(x, y, z, currentBoxes) ? TickPhaseClock.EntityGroup.CARRIAGE
            : TickPhaseClock.EntityGroup.WORLD;
        TickPhaseClock.addEntityNanos(group, nanos);
        long[] total = split.byType.get(type);
        if (total == null) {
            total = new long[1];
            split.byType.put(type, total);
        }
        total[0] += nanos;
    }

    /**
     * The {@code n} costliest entity types since the last call, as {@code name:ms,name:ms} with ms
     * the mean per tick over {@code ticks}, and reset. Empty string when nothing ticked.
     */
    public static String drainTop(Object level, int n, long ticks, Function<Object, String> namer) {
        LevelSplit split = LEVELS.get(level);
        if (split == null || split.byType.isEmpty()) return "";
        String out = formatTop(split.byType, n, ticks, namer);
        split.byType.clear();
        return out;
    }

    /** Pure: package-private for the unit test. */
    static String formatTop(Map<Object, long[]> byType, int n, long ticks, Function<Object, String> namer) {
        List<Map.Entry<Object, long[]>> entries = new ArrayList<>(byType.entrySet());
        entries.sort((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]));
        StringBuilder sb = new StringBuilder(64);
        long divisor = Math.max(1, ticks);
        for (int i = 0; i < entries.size() && i < n; i++) {
            if (i > 0) sb.append(',');
            sb.append(namer.apply(entries.get(i).getKey())).append(':')
                .append(String.format(Locale.ROOT, "%.1f", entries.get(i).getValue()[0] / 1_000_000.0 / divisor));
        }
        return sb.toString();
    }
}
