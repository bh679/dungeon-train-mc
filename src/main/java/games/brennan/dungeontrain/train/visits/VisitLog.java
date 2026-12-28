package games.brennan.dungeontrain.train.visits;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Everyone who has been aboard one drifting build: the visits that came with its lease, and one visit per
 * player of this world, added to for as long as the build stands here.
 *
 * <p>Visits travel on the calls the build makes anyway ({@code SharedUploadFlow}): {@link #takeUnsent} hands
 * over what the relay has not heard yet, {@link #putBack} returns it when the call failed. Written on the
 * server thread and put back from the relay's callback thread, hence the lock.</p>
 */
public final class VisitLog {

    /** The most visits one relay call takes. */
    static final int MAX_PER_CALL = 32;

    /** A player aboard. {@code name} is "" when they have not agreed to be named to other worlds. */
    public record Visitor(UUID id, String name) {}

    /** One line of the Logbook, and whether it is the reader's own. */
    public record Line(VisitRecord visit, boolean mine) {}

    private List<VisitRecord> earlier = List.of();
    private final Map<UUID, VisitTally> here = new LinkedHashMap<>();
    private final Set<String> unsent = new LinkedHashSet<>();

    /** The visits a lease brought, from other worlds. */
    public synchronized void seed(List<VisitRecord> visits) {
        earlier = visits == null ? List.of() : List.copyOf(visits);
    }

    public synchronized void enter(Visitor who, long now) {
        tally(who, now);
    }

    public synchronized void block(Visitor who, long now, boolean placed, String blockId, String area) {
        VisitTally t = tally(who, now);
        t.block(placed, blockId, area);
        unsent.add(t.key());
    }

    /** {@code net}: item id to how many more of it the storage holds than before (negative: fewer). */
    public synchronized void items(Visitor who, long now, Map<String, Integer> net) {
        if (net.isEmpty()) return;
        VisitTally t = tally(who, now);
        t.items(net);
        unsent.add(t.key());
    }

    public synchronized void fuel(Visitor who, long now, int delta) {
        if (delta == 0) return;
        VisitTally t = tally(who, now);
        t.fuel(delta);
        unsent.add(t.key());
    }

    public synchronized void death(Visitor who, long now, String killer) {
        VisitTally t = tally(who, now);
        t.death(killer);
        unsent.add(t.key());
    }

    private VisitTally tally(Visitor who, long now) {
        VisitTally t = here.get(who.id());
        if (t == null) {
            t = new VisitTally(now);
            here.put(who.id(), t);
            unsent.add(t.key());
        }
        if (t.identify(who.id(), who.name())) unsent.add(t.key());
        return t;
    }

    /** What the relay has not heard yet, as much as one call takes; empty when it is up to date. */
    public synchronized JsonArray takeUnsent() {
        JsonArray out = new JsonArray();
        for (VisitTally t : here.values()) {
            if (out.size() >= MAX_PER_CALL) break;
            if (unsent.remove(t.key())) out.add(t.toRecord().toJson());
        }
        return out;
    }

    /** The call carrying {@code sent} failed: those visits go with the next one, as they stand by then. */
    public synchronized void putBack(JsonArray sent) {
        for (JsonElement el : sent) unsent.add(el.getAsJsonObject().get("key").getAsString());
    }

    /** The whole log as {@code reader} sees it: oldest first, the newest {@link VisitRecord#MAX_VISITS}. */
    public synchronized List<Line> lines(UUID reader) {
        String readerUuid = reader.toString().replace("-", "");
        List<Line> out = new ArrayList<>(earlier.size() + here.size());
        for (VisitRecord v : earlier) out.add(new Line(v, readerUuid.equals(v.uuid())));
        here.forEach((id, t) -> out.add(new Line(t.toRecord(), id.equals(reader))));
        out.sort(Comparator.comparingLong(l -> l.visit().ts())); // stable: a tie keeps the order it came in
        return List.copyOf(out.subList(Math.max(0, out.size() - VisitRecord.MAX_VISITS), out.size()));
    }
}
