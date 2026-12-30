package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.ship.ManagedShip;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Whether Sable may wake a held carriage group on its own.
 *
 * <p><b>Why this exists.</b> Sable loads a held sub-level back the moment every chunk under its
 * stored bounds is loaded enough ({@code SubLevelHoldingChunk.canLoadSubLevel}). A train group
 * held just ahead of a force-loaded group meets that every 16 blocks: the pinned group's physics
 * chunk tickets travel forward with the train into the chunk the held one was filed in. The woken
 * group re-anchors to its real pose, which is out past those tickets, so Sable culls it on the
 * next container tick and files it again — a reload, a re-anchor and a serialise every chunk, for
 * a group nobody asked for (the {@code [reanchor] gapTicks=160} loop, {@code filed=} climbing).
 * Dungeon Train already brings back every held group it needs, explicitly, through
 * {@code SableShipyard.reloadFromHolding} (the players' window, the backward frontier, the
 * forward edge, remote players, portals), and that path does not go through
 * {@code canLoadSubLevel}. So while a player is near a train, a group of it outside the window the
 * appender holds is left held instead. That includes the groups between two players who are far
 * apart on one train: each player has their own window and the stretch between them stays held.</p>
 *
 * <p><b>When it stands aside.</b> Only a fresh window counts ({@link #FRESH_TICKS}): with no
 * player near, at world load, or for anything that is not a registered train group, Sable decides
 * exactly as before. That keeps the cases that depend on Sable's own resurrection — a train seen
 * for the first time this session above all — unchanged.</p>
 *
 * <p><b>It stays on through a resume or save hold.</b> The hold starts at every autosave, and
 * standing aside for it let every group waiting on this veto wake in one tick: up to 17 groups and
 * 1,100 extra chunks, released and culled again seconds later (player log 5 Nov 2026). A rider the
 * resume threw off reads as not near, so that case still stands aside.</p>
 *
 * <p>Fed once per tick per train by {@code TrainCarriageAppender.maintainTrailingForceLoadWindow};
 * read by {@code SubLevelHoldingChunkAutoLoadVetoMixin}. Server thread only.</p>
 */
public final class HeldGroupWakeVeto {

    /** A window older than this (game ticks) no longer vetoes anything. */
    static final long FRESH_TICKS = 20L;

    /**
     * The carriage ranges the appender holds resident for one train, and when it said so. Each
     * span is one near-player window including its front slack. Players far apart on one train
     * each have their own, and the groups between them are left held.
     */
    record Window(List<NeedWindow> spans, int groupSize, long tick) {
        Window {
            spans = List.copyOf(spans);
        }

        /** One span {@code [nearMinPIdx, holdTopPIdx]}. */
        Window(int nearMinPIdx, int holdTopPIdx, int groupSize, long tick) {
            this(List.of(new NeedWindow(nearMinPIdx, holdTopPIdx)), groupSize, tick);
        }
    }

    private static final Map<UUID, Window> WINDOWS = new ConcurrentHashMap<>();

    private HeldGroupWakeVeto() {}

    /**
     * Pure core: whether the appender has a window to veto with this tick: a player near a train
     * that has groups, on a non-empty carriage range. Package-private for unit tests.
     */
    static boolean windowApplies(boolean playerNear, int nearMinPIdx, int nearMaxPIdx, boolean trainEmpty) {
        return playerNear && nearMinPIdx <= nearMaxPIdx && !trainEmpty;
    }

    /** The appender holds {@code spans} of {@code trainId} this tick. */
    static void record(UUID trainId, List<NeedWindow> spans, int groupSize, long tick) {
        WINDOWS.put(trainId, new Window(spans, groupSize, tick));
    }

    /** The appender holds no window for {@code trainId} this tick: Sable decides. */
    static void forget(UUID trainId) {
        WINDOWS.remove(trainId);
    }

    /**
     * The carriage ranges the appender holds on {@code trainId}, as last recorded and if still
     * fresh at {@code now}; empty otherwise. Read by the kill-ahead to tell the stretch resting
     * between two players from any other gap in the train.
     */
    public static List<NeedWindow> freshSpans(UUID trainId, long now) {
        Window w = WINDOWS.get(trainId);
        if (w == null || now - w.tick() > FRESH_TICKS || now < w.tick()) return List.of();
        return w.spans();
    }

    /** Drop every window. Session boundary. */
    static void clear() {
        WINDOWS.clear();
    }

    /** Drop every window but those of {@code trainIds}. */
    static void retainTrains(Set<UUID> trainIds) {
        WINDOWS.keySet().retainAll(trainIds);
    }

    /**
     * Whether Sable should leave {@code subLevelId} in holding rather than wake it this tick.
     * False for anything that is not a group of a train with a fresh window.
     */
    public static boolean shouldLeaveHeld(UUID subLevelId, long now) {
        if (subLevelId == null || WINDOWS.isEmpty()) return false;
        for (Map.Entry<UUID, Window> w : WINDOWS.entrySet()) {
            for (Map.Entry<Integer, ManagedShip> g : Trains.knownGroups(w.getKey()).entrySet()) {
                ManagedShip ship = g.getValue();
                if (ship == null || !subLevelId.equals(ship.subLevelId())) continue;
                return leaveHeld(w.getValue(), now, g.getKey());
            }
        }
        return false;
    }

    /**
     * Pure core: leave the group anchored at {@code anchorPIdx} held iff the window is fresh and
     * the group's carriages {@code [anchor, anchor + groupSize − 1]} lie wholly outside every
     * span of it. A window with no usable span vetoes nothing. Package-private for unit tests.
     */
    static boolean leaveHeld(Window w, long now, int anchorPIdx) {
        if (w == null || now - w.tick() > FRESH_TICKS || now < w.tick()) return false;
        boolean anySpan = false;
        for (NeedWindow s : w.spans()) {
            if (s.min() <= s.max()) { anySpan = true; break; }
        }
        if (!anySpan) return false;
        int highest = anchorPIdx + Math.max(1, w.groupSize()) - 1;
        return !NeedWindow.anyOverlaps(w.spans(), anchorPIdx, highest);
    }
}
