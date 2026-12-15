package games.brennan.dungeontrain.perks;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * The tier support rule: every {@link #STEP} points in a perk need one more point, in total, across the
 * perks one tier down that a line (solid or dashed) joins to it. Points 1 to 5 need 1, 6 to 10 need 2, and
 * so on. Tier 3 looks only at tier 2, tier 2 only at tier 1, and tier 1 needs nothing. Unlock levels are
 * held up by unlock levels, active points by active points.
 *
 * <p>Supporters not built yet ("Coming soon") can take no points, so they are left out; a perk with none
 * left has no rule to meet. The rule only judges the next point: points already in are never taken back.</p>
 *
 * @param point      the point (or unlock level) being bought
 * @param tier       the tier that must hold it up
 * @param needed     points needed across {@code supporters}; 0 when the rule doesn't apply
 * @param held       points they hold between them
 * @param supporters the built perks one tier down joined to the perk, in file order
 */
public record PerkSupport(int point, int tier, int needed, int held, List<String> supporters) {

    /** Points in a perk that each point in the tier below holds up. */
    public static final int STEP = 5;

    /** Why a perk can't take its next point, or {@link #NONE}. A shut path is reported before missing support. */
    public enum Block { NONE, PATH, SUPPORT }

    public PerkSupport {
        supporters = List.copyOf(supporters);
    }

    public boolean met() {
        return held >= needed;
    }

    /** Points needed one tier down before a perk can hold {@code point} points. */
    public static int needed(int point) {
        return point <= 0 ? 0 : (point - 1) / STEP + 1;
    }

    /** The rule for taking {@code id} from {@code points} of itself to one more. */
    public static PerkSupport next(PerkTree tree, String id, ToIntFunction<String> points) {
        PerkRegistry.bootstrap();
        return next(tree, id, points, PerkRegistry::isBuilt);
    }

    static PerkSupport next(PerkTree tree, String id, ToIntFunction<String> points, Predicate<String> built) {
        int point = Math.max(0, points.applyAsInt(id)) + 1;
        int tier = tree.perk(id).map(p -> p.tier() - 1).orElse(0);
        List<String> supporters = supporters(tree, id).stream().filter(built).toList();
        int held = supporters.stream().mapToInt(s -> Math.max(0, points.applyAsInt(s))).sum();
        return new PerkSupport(point, tier, supporters.isEmpty() ? 0 : needed(point), held, supporters);
    }

    /** Every perk exactly one tier down that a line joins to {@code id}, built or not. */
    static Set<String> supporters(PerkTree tree, String id) {
        Set<String> out = new LinkedHashSet<>();
        PerkTree.Perk perk = tree.perk(id).orElse(null);
        if (perk == null || perk.isRoot()) return out;
        for (PerkTree.Link l : tree.linksOf(id)) {
            tree.perk(l.other(id)).filter(o -> !o.isRoot() && o.tier() == perk.tier() - 1)
                .ifPresent(o -> out.add(o.id()));
        }
        return out;
    }

    /**
     * What stops {@code id} being unlocked once more. The solid path from the Engine only matters to the
     * first unlock; the support rule matters to every one.
     */
    public static Block unlockBlock(PerkTree tree, String id, ToIntFunction<String> levels) {
        if (levels.applyAsInt(id) <= 0 && !tree.reachableNow(id, other -> levels.applyAsInt(other) > 0)) return Block.PATH;
        return next(tree, id, levels).met() ? Block.NONE : Block.SUPPORT;
    }

    /** What stops one more active point going into {@code id}: no path through active perks, or too little support. */
    public static Block activeBlock(PerkTree tree, String id, ToIntFunction<String> points) {
        if (!tree.activeReachable(id, other -> points.applyAsInt(other) > 0)) return Block.PATH;
        return next(tree, id, points).met() ? Block.NONE : Block.SUPPORT;
    }
}
