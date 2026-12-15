package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkTree;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which classes and perks the menu draws, the web page's test-mode rules ({@code perks.js}
 * {@code classHidden}, {@code classOnCircle}, {@code nextToUnlocked}), except that here only lines unlock
 * points travel along open a neighbour. Immutable and pure: built per
 * frame from the player's unlocks, points and the classes they have hidden.
 *
 * <ul>
 *   <li>A shown class draws every perk.</li>
 *   <li>A hidden class draws only its unlocked perks and, while Advancement Points are held, the perks a
 *       solid line joins to the Engine or an unlocked perk (dashed lines carry active points, not unlocks).</li>
 *   <li>Previewing a class (hovering it in the Classes list) draws all of it.</li>
 *   <li>A class not yet revealed ({@link PerkTree#classRevealed}: its tier 1 hangs off a dashed Engine line
 *       and no tier 1 joined to it is unlocked) draws nothing, whatever else holds, and leaves the circle.</li>
 * </ul>
 *
 * @param off          classes the player has hidden
 * @param preview      the class being previewed, or null
 * @param unlocks      perk id to unlock level
 * @param active       perk id to points this life
 * @param unlockPoints Advancement Points held
 * @param only         when set, the only perks drawn (besides the Engine), whatever else holds; null for the
 *                     usual rules. The death screen's points page draws just the perks that held points.
 * @param shownAnyway  perks drawn whatever the rules above say, so long as their class is on the circle
 *                     anyway: a refused point's path ({@link #showing}). Empty for none.
 * @param unlockedOnly the Activate menu in play ({@link #activating()}): only unlocked perks are drawn, and a
 *                     class with none unlocked leaves the circle. False on the death screen, where locked
 *                     perks show so they can be unlocked.
 */
public record ClassVisibility(PerkTree tree, Set<String> off, String preview, Map<String, Integer> unlocks,
                              Map<String, Integer> active, int unlockPoints, Set<String> only, Set<String> shownAnyway,
                              boolean unlockedOnly) {

    public ClassVisibility(PerkTree tree, Set<String> off, String preview, Map<String, Integer> unlocks,
                           Map<String, Integer> active, int unlockPoints) {
        this(tree, off, preview, unlocks, active, unlockPoints, null);
    }

    public ClassVisibility(PerkTree tree, Set<String> off, String preview, Map<String, Integer> unlocks,
                           Map<String, Integer> active, int unlockPoints, Set<String> only) {
        this(tree, off, preview, unlocks, active, unlockPoints, only, Set.of());
    }

    public ClassVisibility(PerkTree tree, Set<String> off, String preview, Map<String, Integer> unlocks,
                           Map<String, Integer> active, int unlockPoints, Set<String> only, Set<String> shownAnyway) {
        this(tree, off, preview, unlocks, active, unlockPoints, only, shownAnyway, false);
    }

    /** The same for the Activate menu: a perk not yet unlocked is never drawn, a class with none leaves the circle. */
    public ClassVisibility activating() {
        return unlockedOnly ? this : new ClassVisibility(tree, off, preview, unlocks, active, unlockPoints, only, shownAnyway, true);
    }

    public ClassVisibility {
        shownAnyway = shownAnyway == null ? Set.of() : Set.copyOf(shownAnyway);
    }

    /**
     * The same, also drawing {@code ids} (a refused point's path, {@link PathDenial}) where their class is
     * already on the circle, so a locked star the path needs shows without swinging the sky to a new layout.
     */
    public ClassVisibility showing(java.util.Collection<String> ids) {
        if (ids.isEmpty()) return this;
        Set<String> add = new java.util.HashSet<>();
        for (String id : ids) {
            tree.perk(id).ifPresent(p -> {
                if (p.cls() != null && hidden(p) && onCircle(p.cls())) add.add(id);
            });
        }
        return add.isEmpty() ? this : new ClassVisibility(tree, off, preview, unlocks, active, unlockPoints, only, add, unlockedOnly);
    }

    /** Hidden classes take this share of the circle when shown only because points are held. */
    public static final double EXTRA_SHARE = 0.5;

    private boolean unlocked(String id) {
        return PerkTree.ROOT.equals(id) || unlocks.getOrDefault(id, 0) > 0;
    }

    /**
     * Joined to the Engine or an unlocked perk by a line unlock points travel along
     * ({@link PerkTree#carriesUnlock}: solid, or a revealed class's dashed Engine line), whatever class
     * either is in. Other dashed lines are for active points only, so they show nothing here.
     */
    public boolean nextToUnlocked(PerkTree.Perk p) {
        for (PerkTree.Link l : tree.linksOf(p.id())) {
            if (unlocked(l.other(p.id())) && tree.carriesUnlock(l, this::unlocked)) return true;
        }
        return false;
    }

    /** The class shows at all: not still waiting on a neighbouring tier 1 unlock. */
    public boolean revealed(String classId) {
        return tree.classRevealed(classId, this::unlocked);
    }

    /** Hidden from the drawing. The Engine always shows. */
    public boolean hidden(PerkTree.Perk p) {
        if (p.isRoot() || p.cls() == null) return false;
        if (only != null) return !only.contains(p.id());
        if (!revealed(p.cls())) return true;
        if (unlockedOnly) return unlocks.getOrDefault(p.id(), 0) <= 0;
        if (shownAnyway.contains(p.id())) return false;
        if (!off.contains(p.cls()) || p.cls().equals(preview)) return false;
        if (unlocks.getOrDefault(p.id(), 0) > 0) return false;
        return !(unlockPoints > 0 && nextToUnlocked(p));
    }

    /** A class still on the circle: shown, previewed, or with a perk drawn. */
    public boolean onCircle(String classId) {
        if (!revealed(classId)) return false;
        if (!unlockedOnly && (!off.contains(classId) || classId.equals(preview))) return true;
        for (PerkTree.Perk p : tree.perksOf(classId)) if (!hidden(p)) return true;
        return false;
    }

    /** On the circle for its own sake (shown, previewed, or holding an unlock), not only because points are held. */
    public boolean anchored(String classId) {
        if (!revealed(classId)) return false;
        if (!unlockedOnly && (!off.contains(classId) || classId.equals(preview))) return true;
        for (PerkTree.Perk p : tree.perksOf(classId)) if (unlocks.getOrDefault(p.id(), 0) > 0) return true;
        return false;
    }

    /** The class's title is drawn: it has a drawn perk, and a hidden class only once one of its perks is unlocked. */
    public boolean titleShown(String classId) {
        if (only == null && !revealed(classId)) return false;
        boolean anyDrawn = tree.perksOf(classId).stream().anyMatch(p -> !hidden(p));
        if (!anyDrawn) return false;
        if (off.contains(classId) && !classId.equals(preview)) {
            return tree.perksOf(classId).stream().anyMatch(p -> unlocks.getOrDefault(p.id(), 0) > 0);
        }
        return true;
    }

    /** The title takes its colour once a point is in one of the class's perks (or while it glows). */
    public boolean titleLit(String classId, String glow) {
        if (classId.equals(glow)) return true;
        return tree.perksOf(classId).stream().anyMatch(p -> active.getOrDefault(p.id(), 0) > 0);
    }

    /** Previewed: drawn faint. */
    public boolean ghost(PerkTree.Perk p) {
        return preview != null && preview.equals(p.cls());
    }

    /** Classes that hold at least one perk. */
    public static List<PerkTree.PerkClass> liveClasses(PerkTree tree) {
        return tree.classes().stream().filter(c -> !tree.perksOf(c.id()).isEmpty()).toList();
    }

    /** Live classes that show for these unlock levels ({@link PerkTree#classRevealed}), in circle order. */
    public static List<PerkTree.PerkClass> revealedCircleOrder(PerkTree tree, Map<String, Integer> unlocks) {
        return circleOrder(tree).stream()
            .filter(c -> tree.classRevealed(c.id(), id -> unlocks.getOrDefault(id, 0) > 0)).toList();
    }

    /**
     * Live classes in the order they sit round the authored constellation: anticlockwise from Lover
     * (web {@code circleClasses}). Falls back to the first class without a Lover.
     */
    public static List<PerkTree.PerkClass> circleOrder(PerkTree tree) {
        List<PerkTree.PerkClass> all = liveClasses(tree);
        if (all.isEmpty()) return all;
        PerkTree.PerkClass first = all.stream().filter(c -> c.name().equalsIgnoreCase("lover")).findFirst().orElse(all.get(0));
        double a0 = meanAngle(tree, first.id());
        double tau = Math.PI * 2;
        List<PerkTree.PerkClass> sorted = new ArrayList<>(all);
        sorted.sort(Comparator.comparingDouble(c -> (((a0 - meanAngle(tree, c.id())) % tau) + tau) % tau));
        return sorted;
    }

    /** Some of the {@code listed} classes are hidden: the list's heading shows them all, else it hides them all. */
    public static boolean anyOff(Set<String> off, Set<String> listed) {
        return listed.stream().anyMatch(off::contains);
    }

    /**
     * The hidden classes after a click on the Classes list's heading: every listed class shown if any was
     * hidden, else every one hidden. A class not listed (not yet revealed) keeps the choice saved for it.
     */
    public static Set<String> toggleAll(Set<String> off, Set<String> listed) {
        Set<String> next = new HashSet<>(off);
        if (anyOff(off, listed)) next.removeAll(listed);
        else next.addAll(listed);
        return Set.copyOf(next);
    }

    /** Circular mean of the class's perk angles round the Engine. */
    static double meanAngle(PerkTree tree, String classId) {
        double sx = 0, sy = 0;
        for (PerkTree.Perk p : tree.perksOf(classId)) {
            double a = Math.atan2(p.y() - PerkTree.CENTRE, p.x() - PerkTree.CENTRE);
            sx += Math.cos(a);
            sy += Math.sin(a);
        }
        return Math.atan2(sy, sx);
    }
}
