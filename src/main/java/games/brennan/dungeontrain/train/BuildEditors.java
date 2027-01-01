package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.train.visits.VisitLog.Visitor;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Who changed one drifting build since its last upload, so the relay credits them and not whoever holds the
 * lease. Each upload takes the list ({@link #take}); a failed one puts it back.
 *
 * <p>A player who has not agreed to be named is remembered with the name "" and never sent: "someone we may
 * not name did this" is not the same as "nobody knows who did this".</p>
 *
 * <p>Written on the server thread and put back from the relay's callback thread, hence the lock.</p>
 */
public final class BuildEditors {

    /** How long after a click on the build a change to it is still that player's doing. */
    static final long TOUCH_MS = 500L;

    private final Map<UUID, Visitor> edited = new LinkedHashMap<>();
    /** Players whose storage changes are parked ({@link ParkedContainers}), not on their way up yet. */
    private final Map<UUID, Visitor> parked = new LinkedHashMap<>();
    /** Players who handled a decor entity (an item frame, an armor stand). Counted only if the decor changed. */
    private final Map<UUID, Visitor> decor = new LinkedHashMap<>();
    private Visitor toucher;
    private long touchedMs;

    /** {@code who} changed the build. */
    public synchronized void edited(Visitor who, long nowMs) {
        put(edited, who);
        touched(who, nowMs); // the block change that follows is theirs, not an earlier clicker's
    }

    /** {@code who} clicked the build. On its own that changes nothing; see {@link #changed}. */
    public synchronized void touched(Visitor who, long nowMs) {
        toucher = who;
        touchedMs = nowMs;
    }

    /** A block of the build changed: the doing of whoever clicked it a moment ago, if anyone did. */
    public synchronized void changed(long nowMs) {
        if (toucher != null && nowMs - touchedMs <= TOUCH_MS) put(edited, toucher);
    }

    /** {@code who} changed what a container holds, and the change is parked. */
    public synchronized void parked(Visitor who) {
        put(parked, who);
    }

    /** The parked containers were let go; {@code queued} is whether any of them really had changed. */
    public synchronized void parkedReleased(boolean queued) {
        if (queued) parked.values().forEach(who -> put(edited, who));
        parked.clear();
    }

    /** {@code who} put up, took down or hit a decor entity of the build. */
    public synchronized void decorTouched(Visitor who) {
        put(decor, who);
    }

    /** Everyone known to have changed the build since the last upload, first editor first. */
    public synchronized List<Visitor> peek() {
        return List.copyOf(edited.values());
    }

    /** {@link #peek}, forgetting them. {@code decorChanged} is whether this upload carries changed decor. */
    public synchronized List<Visitor> take(boolean decorChanged) {
        if (decorChanged) decor.values().forEach(who -> put(edited, who));
        decor.clear();
        List<Visitor> out = List.copyOf(edited.values());
        edited.clear();
        return out;
    }

    /** The upload that took {@code editors} did not land. What was learnt since about a player wins. */
    public synchronized void putBack(Collection<Visitor> editors) {
        Map<UUID, Visitor> since = new LinkedHashMap<>(edited);
        edited.clear();
        editors.forEach(who -> put(edited, who));
        since.values().forEach(who -> put(edited, who));
    }

    private static void put(Map<UUID, Visitor> into, Visitor who) {
        if (who != null && who.id() != null) into.put(who.id(), who);
    }
}
