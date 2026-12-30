package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeonperks.perks.PerkRegistry;
import games.brennan.dungeonperks.perks.PerkTree;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * The rules for reversing single perk levels at an Archive Bot. One reversal takes one unlock level off one
 * perk; it is booked for a Cosmic Apple and carried out when the player dies. A list of booked reversals
 * names a perk once per level, in the order they were booked, and is always judged in that order. Pure: both
 * the server and the screen ask the same questions here.
 */
public final class ArchiveReversals {

    /** Cosmic Apples one reversal costs, whatever the perk's tier. */
    public static final int APPLES = 1;

    /** Unlock levels once reversals are carried out, and how many of them could not be. */
    public record Applied(Map<String, Integer> levels, int failed) {
        public Applied {
            levels = Map.copyOf(levels);
        }
    }

    private ArchiveReversals() {}

    /** {@code unlocks} with every reversal of {@code booked} carried out that still can be. */
    public static Applied apply(PerkTree tree, Map<String, Integer> unlocks, List<String> booked, Predicate<String> built) {
        Map<String, Integer> levels = new LinkedHashMap<>(unlocks);
        int failed = 0;
        for (String id : booked) {
            if (allowed(tree, levels, id, built)) lower(levels, id);
            else failed++;
        }
        return new Applied(levels, failed);
    }

    /** {@link #apply(PerkTree, Map, List, Predicate)} with the perks this build has. */
    public static Applied apply(PerkTree tree, Map<String, Integer> unlocks, List<String> booked) {
        PerkRegistry.bootstrap();
        return apply(tree, unlocks, booked, PerkRegistry::isBuilt);
    }

    /** Whether one level can come off {@code id}: it is unlocked and nothing else hangs on its last level. */
    static boolean allowed(PerkTree tree, Map<String, Integer> levels, String id, Predicate<String> built) {
        return levels.getOrDefault(id, 0) > 0 && built.test(id)
            && tree.perk(id).filter(p -> !p.isRoot()).isPresent()
            && neededBy(tree, levels, id, built).isEmpty();
    }

    /**
     * The first unlocked perk that would lose its path to the Engine if {@code id} lost a level; empty when
     * none would. Only a perk's last level can cut others off. One already cut off (the tree changed since it
     * was unlocked) holds nothing back.
     */
    static Optional<PerkTree.Perk> neededBy(PerkTree tree, Map<String, Integer> levels, String id, Predicate<String> built) {
        if (levels.getOrDefault(id, 0) != 1) return Optional.empty();
        Predicate<String> now = p -> levels.getOrDefault(p, 0) > 0;
        Predicate<String> after = p -> !p.equals(id) && now.test(p);
        Predicate<String> passThrough = p -> !built.test(p);
        return tree.perks().stream()
            .filter(p -> !p.isRoot() && after.test(p.id()))
            .filter(p -> tree.pathOpen(p.id(), now, passThrough, false) && !tree.pathOpen(p.id(), after, passThrough, false))
            .findFirst();
    }

    /** {@link #neededBy(PerkTree, Map, String, Predicate)} with the perks this build has. */
    public static Optional<PerkTree.Perk> neededBy(PerkTree tree, Map<String, Integer> levels, String id) {
        PerkRegistry.bootstrap();
        return neededBy(tree, levels, id, PerkRegistry::isBuilt);
    }

    private static void lower(Map<String, Integer> levels, String id) {
        int next = levels.get(id) - 1;
        if (next > 0) levels.put(id, next);
        else levels.remove(id);
    }
}
