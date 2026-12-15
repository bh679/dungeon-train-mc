package games.brennan.dungeontrain.perks;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Why a perk's path is shut, as the menu shows it when a point is turned down: the shortest run of lines
 * from the perk back to the open part of the tree (the Engine, or a perk already holding points), and the
 * perks on it that still need points. Same rules as {@link PerkTree#pathOpen}, so what is shown is exactly
 * what is missing.
 *
 * @param path     the perk first, then each star along the way, ending on the open star it joins; empty
 *                 when the path is already open or there is no way through at all
 * @param blockers the stars on {@code path} that need points first (never its ends, never a Coming soon
 *                 star, never one already holding points)
 * @param fan      {@code path} is not a run but the perk and the stars one tier down that must hold it up
 *                 ({@link #forSupport}): a line joins the first to each of the others
 */
public record PerkBlockingPath(List<String> path, List<String> blockers, boolean fan) {

    public static final PerkBlockingPath NONE = new PerkBlockingPath(List.of(), List.of());

    public PerkBlockingPath {
        path = List.copyOf(path);
        blockers = List.copyOf(blockers);
    }

    public PerkBlockingPath(List<String> path, List<String> blockers) {
        this(path, blockers, false);
    }

    public boolean isEmpty() {
        return path.isEmpty();
    }

    /** What an unlock point is missing on its way to {@code id} (solid lines through unlocked perks). */
    public static PerkBlockingPath forUnlock(PerkTree tree, String id, Predicate<String> unlocked, Predicate<String> passThrough) {
        return of(tree, id, unlocked, passThrough, false);
    }

    /** What an active point is missing on its way to {@code id} (solid or dashed lines through active perks). */
    public static PerkBlockingPath forActive(PerkTree tree, String id, Predicate<String> hasActive, Predicate<String> passThrough) {
        return of(tree, id, hasActive, passThrough, true);
    }

    /**
     * The stars that must hold more points before {@code id} takes another ({@link PerkSupport}): every built
     * one a line joins to it, whatever it holds, since a point in any of them counts. Stars {@code shown}
     * turns away (a class not revealed yet) are left out.
     */
    public static PerkBlockingPath forSupport(PerkTree tree, String id, ToIntFunction<String> points, Predicate<String> shown) {
        PerkSupport support = PerkSupport.next(tree, id, points);
        if (support.met()) return NONE;
        List<String> stars = support.supporters().stream().filter(shown).toList();
        List<String> path = new ArrayList<>();
        path.add(id);
        path.addAll(stars);
        return new PerkBlockingPath(path, stars, true);
    }

    static PerkBlockingPath of(PerkTree tree, String id, Predicate<String> hold, Predicate<String> passThrough,
                               boolean dashesCount) {
        Predicate<String> comingSoon = passThrough;
        passThrough = tree.standIns(passThrough);
        Predicate<String> standIn = passThrough;
        // a Coming soon star that is no stand-in (tier 1) can never take points, so no path runs through it
        Predicate<String> dead = other -> !PerkTree.ROOT.equals(other) && comingSoon.test(other) && !standIn.test(other) && !hold.test(other);
        if (!tree.has(id) || PerkTree.ROOT.equals(id) || tree.pathOpen(id, hold, passThrough, dashesCount)) return NONE;
        Set<String> open = tree.openSet(hold, passThrough, dashesCount);
        Map<String, String> cameFrom = new HashMap<>();
        Deque<String> queue = new ArrayDeque<>();
        cameFrom.put(id, null);
        queue.add(id);
        while (!queue.isEmpty()) {
            String cur = queue.poll();
            for (PerkTree.Link l : tree.linksOf(cur)) {
                String other = l.other(cur);
                if (!tree.has(other) || cameFrom.containsKey(other) || dead.test(other)) continue;
                // the path runs from other to cur, so other is where the line is crossed from
                if (!tree.steps(l, other, hold, passThrough, dashesCount)) continue;
                cameFrom.put(other, cur);
                if (open.contains(other)) return build(other, cameFrom, hold, passThrough);
                queue.add(other);
            }
        }
        return NONE;
    }

    private static PerkBlockingPath build(String openEnd, Map<String, String> cameFrom, Predicate<String> hold,
                                          Predicate<String> passThrough) {
        List<String> path = new ArrayList<>();
        for (String at = openEnd; at != null; at = cameFrom.get(at)) path.add(at);
        Collections.reverse(path);
        List<String> blockers = new ArrayList<>();
        for (int i = 1; i < path.size() - 1; i++) {
            String at = path.get(i);
            if (!hold.test(at) && !passThrough.test(at)) blockers.add(at);
        }
        return new PerkBlockingPath(path, blockers);
    }

    /** Whether the line between {@code a} and {@code b} is on the path, either way round. */
    public boolean hasLink(String a, String b) {
        if (fan) {
            String hub = path.get(0);
            return !a.equals(b) && (hub.equals(a) && path.contains(b) || hub.equals(b) && path.contains(a));
        }
        for (int i = 0; i + 1 < path.size(); i++) {
            String x = path.get(i), y = path.get(i + 1);
            if ((x.equals(a) && y.equals(b)) || (x.equals(b) && y.equals(a))) return true;
        }
        return false;
    }
}
