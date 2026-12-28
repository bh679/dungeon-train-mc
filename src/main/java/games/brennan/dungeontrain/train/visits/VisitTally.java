package games.brennan.dungeontrain.train.visits;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A visit still being added to: everything one player has done aboard one build in this world. Only
 * {@link VisitLog} touches it, under its own lock; everyone else sees the {@link #toRecord} copy.
 */
final class VisitTally {

    /** Fewer changes than this say what was built, not where. */
    static final int AREA_MIN_CHANGES = 4;
    /** Share of the changes one part of the carriage needs before the line names it. */
    static final double AREA_SHARE = 0.6;

    private final String key = UUID.randomUUID().toString();
    private final long ts;
    private String uuid = "";
    private String name = "";
    private int fuel;
    private int placed;
    private int broken;
    private boolean died;
    private String killer = "";
    private final Map<String, Integer> areas = new HashMap<>();
    private final Map<String, Integer> placedBlocks = new HashMap<>();
    private final Map<String, Integer> brokenBlocks = new HashMap<>();
    /** Item id to what they left less what they took of it, over the whole visit. */
    private final Map<String, Integer> items = new HashMap<>();

    VisitTally(long ts) {
        this.ts = ts;
    }

    String key() { return key; }

    /** Whose visit it is, as far as they let it be known. True when that changed. */
    boolean identify(UUID player, String shownName) {
        String nextUuid = shownName.isEmpty() ? "" : player.toString().replace("-", "");
        if (nextUuid.equals(uuid) && shownName.equals(name)) return false;
        uuid = nextUuid;
        name = shownName;
        return true;
    }

    void block(boolean place, String blockId, String area) {
        if (place) placed++;
        else broken++;
        (place ? placedBlocks : brokenBlocks).merge(blockId, 1, Integer::sum);
        areas.merge(area, 1, Integer::sum);
    }

    void items(Map<String, Integer> net) {
        net.forEach((id, n) -> items.merge(id, n, Integer::sum));
    }

    /** Never below none: taking out coal somebody else put in is not a debt. */
    void fuel(int delta) {
        fuel = Math.max(0, fuel + delta);
    }

    void death(String killerId) {
        died = true;
        killer = killerId;
    }

    VisitRecord toRecord() {
        Map<String, Integer> left = new HashMap<>(), taken = new HashMap<>();
        items.forEach((id, n) -> {
            if (n > 0) left.put(id, n);
            if (n < 0) taken.put(id, -n);
        });
        return new VisitRecord(key, ts, uuid, name, fuel, placed, broken, sum(left), sum(taken), died, area(),
                VisitRecord.cleanId(most(placed >= broken ? placedBlocks : brokenBlocks)),
                VisitRecord.cleanId(most(left)), VisitRecord.cleanId(most(taken)), VisitRecord.cleanId(killer), "");
    }

    private String area() {
        int changes = placed + broken;
        String top = most(areas);
        return changes >= AREA_MIN_CHANGES && !top.isEmpty() && areas.get(top) >= changes * AREA_SHARE ? top : "";
    }

    private static int sum(Map<String, Integer> counts) {
        return counts.values().stream().mapToInt(Integer::intValue).sum();
    }

    /** The key with the highest count, ties to the first by name so the line never flickers; "" for none. */
    private static String most(Map<String, Integer> counts) {
        String best = "";
        int bestCount = 0;
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() > bestCount || (e.getValue() == bestCount && e.getKey().compareTo(best) < 0)) {
                best = e.getKey();
                bestCount = e.getValue();
            }
        }
        return best;
    }
}
