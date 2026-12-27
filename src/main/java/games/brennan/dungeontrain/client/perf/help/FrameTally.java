package games.brennan.dungeontrain.client.perf.help;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import games.brennan.dungeontrain.perfhelp.PerfMeasure;

import javax.annotation.Nullable;

/**
 * Frame times and server ticks over a stretch of play, as 1 ms buckets. Unlike {@code FrameTimeWindow} it can be
 * added to another one and saved, which a measurement spread over several worlds and game starts needs. Recording a
 * frame is one array increment. No Minecraft types.
 */
final class FrameTally {

    /** Frames of this many milliseconds or more share the last bucket. */
    static final int BUCKETS = 250;
    private static final long NS_PER_MS = 1_000_000L;
    private static final int STUTTER_MS = 50;

    private final long[] buckets = new long[BUCKETS + 1];
    private long frames;
    private long ns;
    private double tickMsSum;
    private long ticks;

    void frame(long frameNs) {
        if (frameNs <= 0) return;
        buckets[(int) Math.min(frameNs / NS_PER_MS, BUCKETS)]++;
        frames++;
        ns += frameNs;
    }

    void tick(double avgTickMs) {
        if (avgTickMs <= 0) return;
        tickMsSum += avgTickMs;
        ticks++;
    }

    void add(FrameTally other) {
        for (int i = 0; i < buckets.length; i++) buckets[i] += other.buckets[i];
        frames += other.frames;
        ns += other.ns;
        tickMsSum += other.tickMsSum;
        ticks += other.ticks;
    }

    double seconds() {
        return ns / 1e9;
    }

    /** What it says, or null with less than {@code minSeconds} of play. {@code cap}: the frame limit, 0 for none. */
    @Nullable
    PerfMeasure measure(double minSeconds, int cap) {
        if (frames == 0 || seconds() < minSeconds) return null;
        long stutters = 0;
        for (int i = STUTTER_MS; i < buckets.length; i++) stutters += buckets[i];
        return new PerfMeasure((float) (1000.0 / percentileMs(0.50)), (float) percentileMs(0.99),
            (float) (stutters * 60.0 / seconds()), ticks == 0 ? PerfMeasure.NONE : (float) (tickMsSum / ticks),
            cap, (int) Math.round(seconds()));
    }

    /** The frame time {@code q} of frames were under, placed inside its bucket by how far into it the rank falls. */
    private double percentileMs(double q) {
        double rank = q * frames;
        double seen = 0;
        for (int i = 0; i < buckets.length; i++) {
            if (buckets[i] > 0 && seen + buckets[i] >= rank) return Math.max(0.1, i + (rank - seen) / buckets[i]);
            seen += buckets[i];
        }
        return BUCKETS;
    }

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        JsonArray b = new JsonArray(); // [bucket, count, …], used buckets only
        for (int i = 0; i < buckets.length; i++) {
            if (buckets[i] == 0) continue;
            b.add(i);
            b.add(buckets[i]);
        }
        o.add("buckets", b);
        o.addProperty("ns", ns);
        o.addProperty("tickMsSum", tickMsSum);
        o.addProperty("ticks", ticks);
        return o;
    }

    static FrameTally fromJson(JsonObject o) {
        FrameTally t = new FrameTally();
        JsonArray b = o.getAsJsonArray("buckets");
        for (int i = 0; i + 1 < b.size(); i += 2) {
            long count = Math.max(0, b.get(i + 1).getAsLong());
            t.buckets[Math.max(0, Math.min(BUCKETS, b.get(i).getAsInt()))] += count;
            t.frames += count;
        }
        t.ns = Math.max(0, o.get("ns").getAsLong());
        t.tickMsSum = o.get("tickMsSum").getAsDouble();
        t.ticks = o.get("ticks").getAsLong();
        return t;
    }
}
