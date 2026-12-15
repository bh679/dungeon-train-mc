package games.brennan.dungeontrain.perks;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The perks constellation as the editor laid it out: classes, stars and the lines between them, in
 * the editor's 800 x 800 space with The Engine at {@link #CENTRE}. Immutable; built once by
 * {@link PerkTreeLoader} from {@code data/dungeontrain/perks/tree.json} and read by the menu (positions,
 * names) and the server (costs, reachability). Nothing in the mod re-lays it out.
 *
 * <p>Reachability is the one rule both sides must agree on. An unlock point goes into a perk only along
 * a <b>solid</b> (requirement) path from the Engine through unlocked perks ({@link #reachableNow}); an
 * active point goes in along a path of solid or dashed lines through perks holding active points this
 * life ({@link #activeReachable}). Perks not built yet ("Coming soon") count as holding points on
 * both, but only along solid lines: a dashed line touching a Coming soon star carries nothing, so a run
 * of unbuilt stars never opens a perk that has no held path of its own. Lines count either way round.
 * On top of the path, the tier below must hold a perk up as it fills: {@link PerkSupport}.</p>
 *
 * <p>A class whose tier 1 perk hangs off the Engine by a <b>dashed</b> line only ({@link #gatedT1}) is
 * hidden until it is revealed ({@link #classRevealed}): until a tier 1 perk joined to that one by a line
 * is unlocked. Once revealed, its dashed Engine line carries unlock points like a solid one.</p>
 */
public final class PerkTree {

    public static final String ROOT = "root";
    public static final double CENTRE = 400.0;
    public static final double SIZE = 800.0;

    public record PerkClass(String id, String name, int colour) {}

    /**
     * @param point the per-point effect line, or empty when the editor has none for it
     * @param lift how far the Engine Star raises this star above where its class's tilt puts it, in the same
     *             units as x/y (0 for none); only the 3D Engine Star uses it
     * @param at3d the star's own place in the 3D Engine Star, {@link Point3d} from The Engine in x/y's units,
     *             or null to derive it from x/y (class tilt plus lift). Only the 3D Engine Star uses it, so it
     *             frees the 3D shape from the flat map (menu, sky, nap)
     */
    public record Perk(String id, String cls, String name, String desc, String point, int tier, double x, double y,
                       double lift, Point3d at3d) {
        public Perk(String id, String cls, String name, String desc, String point, int tier, double x, double y) {
            this(id, cls, name, desc, point, tier, x, y, 0.0, null);
        }

        public boolean isRoot() {
            return ROOT.equals(id);
        }

        public int unlockCost() {
            return isRoot() ? 0 : PerkDef.unlockCostFor(tier);
        }

        public double distanceToCentre() {
            return Math.hypot(x - CENTRE, y - CENTRE);
        }
    }

    /**
     * A point round The Engine in the editor's units: {@code east} along +x of the flat map, {@code up} straight
     * up, {@code south} along +y of the flat map.
     */
    public record Point3d(double east, double up, double south) {}

    public enum LinkKind { REQ, CROSS }

    public record Link(String a, String b, LinkKind kind, boolean oneWay) {
        public boolean touches(String id) {
            return a.equals(id) || b.equals(id);
        }

        public String other(String id) {
            return a.equals(id) ? b : a;
        }
    }

    private final int version;
    private final List<PerkClass> classes;
    private final List<Perk> perks;
    private final List<Link> links;
    private final Map<String, Perk> byId;
    private final Map<String, PerkClass> classById;
    private final Map<String, List<Link>> linksById;

    PerkTree(int version, List<PerkClass> classes, List<Perk> perks, List<Link> links) {
        this.version = version;
        this.classes = List.copyOf(classes);
        this.perks = List.copyOf(perks);
        this.links = List.copyOf(links);
        Map<String, Perk> ids = new LinkedHashMap<>();
        perks.forEach(p -> ids.put(p.id(), p));
        this.byId = Collections.unmodifiableMap(ids);
        Map<String, PerkClass> cls = new LinkedHashMap<>();
        classes.forEach(c -> cls.put(c.id(), c));
        this.classById = Collections.unmodifiableMap(cls);
        Map<String, List<Link>> adj = new LinkedHashMap<>();
        for (Link l : links) {
            adj.computeIfAbsent(l.a(), k -> new java.util.ArrayList<>()).add(l);
            adj.computeIfAbsent(l.b(), k -> new java.util.ArrayList<>()).add(l);
        }
        adj.replaceAll((k, v) -> List.copyOf(v));
        this.linksById = Collections.unmodifiableMap(adj);
    }

    public int version() {
        return version;
    }

    public List<PerkClass> classes() {
        return classes;
    }

    public List<Perk> perks() {
        return perks;
    }

    public List<Link> links() {
        return links;
    }

    public Optional<Perk> perk(String id) {
        return Optional.ofNullable(id == null ? null : byId.get(id));
    }

    public Optional<PerkClass> perkClass(String id) {
        return Optional.ofNullable(id == null ? null : classById.get(id));
    }

    public Perk root() {
        return byId.get(ROOT);
    }

    /** Every link touching {@code id}, in file order. */
    public List<Link> linksOf(String id) {
        return linksById.getOrDefault(id, List.of());
    }

    /** Perks of one class, nearest the Engine first. */
    public List<Perk> perksOf(String classId) {
        return perks.stream().filter(p -> classId.equals(p.cls()))
            .sorted(java.util.Comparator.comparingDouble(Perk::distanceToCentre)).toList();
    }

    /** The class's perk linked straight to the Engine, if any (its title hangs off that line). */
    public Optional<Perk> firstPerkOf(String classId) {
        return linksOf(ROOT).stream().map(l -> l.other(ROOT)).map(byId::get)
            .filter(p -> p != null && classId.equals(p.cls())).findFirst();
    }

    /**
     * A tier 1 perk joined to the Engine by a dashed line and no solid one: its class stays hidden until
     * revealed ({@link #classRevealed}). The editor's dashed Engine line is the whole marker.
     */
    public boolean gatedT1(Perk p) {
        if (p == null || p.isRoot() || p.tier() != 1) return false;
        boolean dashed = false;
        for (Link l : linksOf(p.id())) {
            if (!ROOT.equals(l.other(p.id()))) continue;
            if (l.kind() == LinkKind.REQ) return false;
            dashed = true;
        }
        return dashed;
    }

    /**
     * Whether the class shows and can be unlocked into: it has no {@linkplain #gatedT1 gated} tier 1 perk,
     * or that perk is unlocked, or a tier 1 perk joined to it by any line is. Unknown classes are revealed.
     */
    public boolean classRevealed(String classId, Predicate<String> unlocked) {
        for (Perk p : perksOf(classId)) {
            if (!gatedT1(p)) continue;
            if (unlocked.test(p.id())) return true;
            for (Link l : linksOf(p.id())) {
                Perk o = byId.get(l.other(p.id()));
                if (o != null && !o.isRoot() && o.tier() == 1 && unlocked.test(o.id())) return true;
            }
            return false;
        }
        return true;
    }

    /** A dashed Engine line to a gated tier 1 perk whose class is revealed: it carries like a solid line. */
    private boolean openGate(Link l, Predicate<String> unlocked) {
        if (l.kind() != LinkKind.CROSS || !l.touches(ROOT)) return false;
        Perk p = byId.get(l.other(ROOT));
        return gatedT1(p) && classRevealed(p.cls(), unlocked);
    }

    /**
     * Whether unlock points travel along {@code l}: a solid line, or a revealed class's dashed Engine line
     * ({@link #openGate}). Other dashed lines carry active points only.
     */
    public boolean carriesUnlock(Link l, Predicate<String> unlocked) {
        return l.kind() == LinkKind.REQ || openGate(l, unlocked);
    }

    /**
     * Whether {@code id} may be unlocked now, given which perks are unlocked. The Engine itself is
     * never unlockable; an unknown id is not reachable.
     */
    public boolean reachable(String id, Predicate<String> unlocked) {
        return reachable(id, unlocked, other -> false);
    }

    /**
     * As {@link #reachable(String, Predicate)}, where a {@code passThrough} perk (one not built yet,
     * "Coming soon") counts as a step on the path: a solid line from the Engine or an unlocked perk
     * through any run of pass-through perks opens {@code id}. A pass-through perk is never itself
     * unlocked by this, only crossed.
     */
    public boolean reachable(String id, Predicate<String> unlocked, Predicate<String> passThrough) {
        Perk p = byId.get(id);
        if (p == null || p.isRoot()) return false;
        Set<String> seen = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        seen.add(id);
        queue.add(id);
        while (!queue.isEmpty()) {
            String cur = queue.poll();
            for (Link l : linksOf(cur)) {
                if (!carriesUnlock(l, unlocked)) continue;
                String other = l.other(cur);
                if (ROOT.equals(other) || unlocked.test(other)) return true;
                if (passThrough.test(other) && seen.add(other)) queue.add(other);
            }
        }
        return false;
    }

    public boolean reachable(String id, PerkState state) {
        return reachable(id, state::isUnlocked);
    }

    /**
     * Whether an unlock point may go into {@code id} now: a <b>solid</b> path runs from the Engine to it
     * through unlocked perks, perks not built yet ("Coming soon") counting as unlocked.
     */
    public boolean reachableNow(String id, Predicate<String> unlocked) {
        return pathOpen(id, unlocked, other -> !PerkRegistry.isBuilt(other), false);
    }

    /**
     * Whether an active point may go into {@code id} now: a path of solid <b>or dashed</b> lines runs from
     * the Engine to it through perks holding active points, perks not built yet counting as holding some.
     */
    public boolean activeReachable(String id, Predicate<String> hasActive) {
        return pathOpen(id, hasActive, other -> !PerkRegistry.isBuilt(other), true);
    }

    /**
     * The path rule behind {@link #reachableNow} and {@link #activeReachable}: flood out from the Engine
     * over solid lines (and dashed ones when {@code dashesCount}), entering only perks that {@code hold}
     * points or are {@code passThrough}; {@code id} is open when one of those lines joins it to the
     * flooded set. Links count either way round. The Engine and unknown ids are never open.
     */
    public boolean pathOpen(String id, Predicate<String> hold, Predicate<String> passThrough, boolean dashesCount) {
        Perk p = byId.get(id);
        if (p == null || p.isRoot()) return false;
        passThrough = standIns(passThrough);
        for (String open : openSet(hold, passThrough, dashesCount)) {
            for (Link l : linksOf(open)) {
                if (l.other(open).equals(id) && steps(l, open, hold, passThrough, dashesCount)) return true;
            }
        }
        return false;
    }

    /**
     * The flooded set behind {@link #pathOpen}: the Engine and every perk a path reaches through perks that
     * {@code hold} points or are {@code passThrough}. A perk joined by a carrying line to one of these is open.
     */
    Set<String> openSet(Predicate<String> hold, Predicate<String> passThrough, boolean dashesCount) {
        passThrough = standIns(passThrough);
        Set<String> carried = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        carried.add(ROOT);
        queue.add(ROOT);
        while (!queue.isEmpty()) {
            String cur = queue.poll();
            for (Link l : linksOf(cur)) {
                if (!steps(l, cur, hold, passThrough, dashesCount)) continue;
                String other = l.other(cur);
                if (!byId.containsKey(other) || carried.contains(other)) continue;
                if (hold.test(other) || passThrough.test(other)) {
                    carried.add(other);
                    queue.add(other);
                }
            }
        }
        return carried;
    }

    /**
     * Whether a path may cross {@code l} from {@code from}: a solid line, the Engine's open gate, or (when
     * {@code dashesCount}) a dashed line with no Coming soon star at either end. A Coming soon star stands
     * in for held points on solid lines only; otherwise Engine ┄ Drift Chance ── Bonus Blocks ┄ Luck, all
     * unbuilt in between, opened Luck with nothing held.
     */
    boolean steps(Link l, String from, Predicate<String> hold, Predicate<String> passThrough, boolean dashesCount) {
        if (l.kind() == LinkKind.REQ || (ROOT.equals(from) && openGate(l, hold))) return true;
        if (!dashesCount || l.kind() != LinkKind.CROSS) return false;
        return !comingSoon(from, hold, passThrough) && !comingSoon(l.other(from), hold, passThrough);
    }

    /** A star standing in for held points only because it is not built yet (the Engine never is). */
    private static boolean comingSoon(String id, Predicate<String> hold, Predicate<String> passThrough) {
        return !ROOT.equals(id) && passThrough.test(id) && !hold.test(id);
    }

    /**
     * The Coming soon stars that may stand in for held points: every {@code passThrough} star but a tier 1
     * one. A tier 1 perk opens its class, so while it is Coming soon nothing behind it opens through it
     * (Drift Chance, 2026-12-12). Safe to apply twice.
     */
    Predicate<String> standIns(Predicate<String> passThrough) {
        return id -> {
            if (!passThrough.test(id)) return false;
            Perk p = byId.get(id);
            return p == null || p.isRoot() || p.tier() != 1;
        };
    }

    /** Whether {@code id} is a perk of this tree (the Engine included). */
    boolean has(String id) {
        return byId.containsKey(id);
    }

    /** Ids joined to the Engine by some chain of links, the Engine included. */
    public Set<String> connectedToRoot() {
        Set<String> seen = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        seen.add(ROOT);
        queue.add(ROOT);
        while (!queue.isEmpty()) {
            String cur = queue.poll();
            for (Link l : linksOf(cur)) {
                String other = l.other(cur);
                if (seen.add(other)) queue.add(other);
            }
        }
        return seen;
    }

    /**
     * The same tree with some stars moved (display only: the menu's class layout). Perks missing from
     * {@code positions} keep their place; ids, links and costs are unchanged.
     */
    public PerkTree withPositions(Map<String, double[]> positions) {
        if (positions.isEmpty()) return this;
        List<Perk> moved = new java.util.ArrayList<>(perks.size());
        for (Perk p : perks) {
            double[] xy = positions.get(p.id());
            moved.add(xy == null ? p : new Perk(p.id(), p.cls(), p.name(), p.desc(), p.point(), p.tier(), xy[0], xy[1], p.lift(), p.at3d()));
        }
        return new PerkTree(version, classes, moved, links);
    }

    /** Sum of the unlock costs of every unlocked perk the tree knows, once each. */
    public int unlockCostOf(Set<String> unlocked) {
        int total = 0;
        for (String id : unlocked) {
            Perk p = byId.get(id);
            if (p != null) total += p.unlockCost();
        }
        return total;
    }

    /** Advancement Points spent on these unlock levels: each level costs the perk's flat tier price. */
    public int unlockCostOf(java.util.Map<String, Integer> unlocks) {
        int total = 0;
        for (java.util.Map.Entry<String, Integer> e : unlocks.entrySet()) {
            Perk p = byId.get(e.getKey());
            if (p != null) total += p.unlockCost() * Math.max(0, e.getValue());
        }
        return total;
    }
}
