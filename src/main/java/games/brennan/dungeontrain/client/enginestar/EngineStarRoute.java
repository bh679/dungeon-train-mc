package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.PerkTree;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The quickest ways to a perk from what is already walked: every line on any route of the fewest lines
 * from {@code target} back to the Engine or a perk holding points, over lines (solid or dashed, either way
 * round) between drawn stars. When several routes tie, all of them. Hovering a star draws these as if they
 * were active, so the player sees what activating it could light up. Pure.
 */
public final class EngineStarRoute {

    private EngineStarRoute() {}

    /** The lines on the quickest routes to {@code target}, or none when it is already walked or can't be reached. */
    public static Set<PerkTree.Link> to(PerkTree tree, String target, Predicate<String> active, Predicate<String> drawn) {
        if (target == null || active.test(target)) return Set.of();
        // steps out from the target, ending at the first walked star on each way (never through one)
        Map<String, Integer> fromTarget = new HashMap<>();
        fromTarget.put(target, 0);
        Deque<String> queue = new ArrayDeque<>(java.util.List.of(target));
        int best = Integer.MAX_VALUE;
        while (!queue.isEmpty()) {
            String at = queue.poll();
            int d = fromTarget.get(at);
            if (d >= best) continue;
            for (PerkTree.Link l : tree.linksOf(at)) {
                String next = l.other(at);
                if (fromTarget.containsKey(next) || !drawn.test(next)) continue;
                fromTarget.put(next, d + 1);
                if (active.test(next)) best = Math.min(best, d + 1);
                else queue.add(next);
            }
        }
        if (best == Integer.MAX_VALUE) return Set.of();
        // steps in from the walked stars, through unwalked drawn ones
        Map<String, Integer> toWalked = new HashMap<>();
        Deque<String> in = new ArrayDeque<>();
        for (PerkTree.Perk p : tree.perks()) {
            if (active.test(p.id()) && drawn.test(p.id())) {
                toWalked.put(p.id(), 0);
                in.add(p.id());
            }
        }
        if (active.test(PerkTree.ROOT) && !toWalked.containsKey(PerkTree.ROOT)) {
            toWalked.put(PerkTree.ROOT, 0);
            in.add(PerkTree.ROOT);
        }
        while (!in.isEmpty()) {
            String at = in.poll();
            int d = toWalked.get(at);
            for (PerkTree.Link l : tree.linksOf(at)) {
                String next = l.other(at);
                if (toWalked.containsKey(next) || !drawn.test(next) || active.test(next)) continue;
                toWalked.put(next, d + 1);
                in.add(next);
            }
        }
        // a line lies on a quickest route when going out along it from the target's side lands exactly on time
        Set<PerkTree.Link> out = new LinkedHashSet<>();
        for (PerkTree.Link l : tree.links()) {
            if (onRoute(l.a(), l.b(), best, fromTarget, toWalked, active)
                || onRoute(l.b(), l.a(), best, fromTarget, toWalked, active)) {
                out.add(l);
            }
        }
        return out;
    }

    private static boolean onRoute(String near, String far, int best, Map<String, Integer> fromTarget,
                                   Map<String, Integer> toWalked, Predicate<String> active) {
        Integer a = fromTarget.get(near), b = toWalked.get(far);
        return a != null && b != null && !active.test(near) && a + 1 + b == best;
    }
}
