package games.brennan.dungeontrain.trainperks;

import games.brennan.dungeonperks.perks.PerkPoints;
import games.brennan.dungeonperks.perks.PerkRankCost;
import games.brennan.dungeonperks.perks.PerkRegistry;
import games.brennan.dungeonperks.perks.PerkSpend;
import games.brennan.dungeonperks.perks.PerkState;
import games.brennan.dungeonperks.perks.PerkTree;
import games.brennan.dungeonperks.perks.PerkTreeLoader;
import games.brennan.dungeonperks.perks.Perks;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeonperks.perks.item.CosmicAppleHoldings;
import games.brennan.dungeonperks.perks.registry.PerkItems;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Whether anyone still has a use for a cosmic apple. Apples buy perk ranks for this life; once every rank a
 * player could buy is bought, or their balance plus the apples they carry already pays for the ranks still
 * open, more apples are dead loot, unless an Archive Bot is still owed some for a perk reset. Apples stop turning up ({@link CosmicAppleDrops}, {@link TimedPotApple},
 * {@link FirstAppleBoost}) while nobody online needs one, and come back on their own when someone does
 * (a new unlock, a new life). Judged live, unlike {@link CosmicAppleDrops#open}, which never closes again.
 */
public final class AppleNeed {

    private AppleNeed() {}

    // ---- pure rules ----

    /**
     * Ranks still buyable this life: unlocked, built perks below their unlock level that a points path can
     * reach, the same checks {@code PerkSpendPacket.refusal} makes. A star behind another star that can still
     * take ranks counts (filling that one opens the path); one behind a locked perk does not.
     */
    static int openRanks(PerkState state, PerkTree tree, Predicate<String> isBuilt) {
        Set<String> fillable = new HashSet<>();
        Predicate<String> holds = id -> state.activePoints(id) > 0 || fillable.contains(id);
        Predicate<String> passThrough = id -> !isBuilt.test(id);
        boolean grew = true;
        while (grew) {
            grew = false;
            for (PerkTree.Perk p : tree.perks()) {
                String id = p.id();
                if (p.isRoot() || fillable.contains(id) || !isBuilt.test(id)) continue;
                if (state.activePoints(id) >= state.unlockLevel(id)) continue; // locked or full
                if (!tree.pathOpen(id, holds, passThrough, true)) continue;
                fillable.add(id);
                grew = true;
            }
        }
        int open = 0;
        for (String id : fillable) open += state.unlockLevel(id) - state.activePoints(id);
        return open;
    }

    /** Active points the next {@code open} ranks cost, with {@code ranksBought} already held this life. */
    static long remainingCost(int ranksBought, int open) {
        if (open <= 0) return 0;
        return (long) PerkRankCost.totalCost(ranksBought + open) - PerkRankCost.totalCost(ranksBought);
    }

    /** True when {@code balance} plus {@code heldPoints} already pays for {@code remaining}. */
    static boolean covered(long remaining, int balance, long heldPoints) {
        return remaining <= (long) Math.max(0, balance) + Math.max(0, heldPoints);
    }

    // ---- server ----

    /** True when {@code player} has no use for another apple this life, for their ranks or for a perk reset. */
    public static boolean satisfied(ServerPlayer player) {
        if (PerkPoints.isUnlimited(player)) return true;
        return ranksSatisfied(player) && resetSatisfied(player);
    }

    /**
     * True when the plain Cosmic Apples {@code player} carries cover what an Archive Bot still asks for
     * their perk reset; always, until they unlock Reset perks there.
     */
    private static boolean resetSatisfied(ServerPlayer player) {
        int owed = games.brennan.dungeontrain.archivebot.archive.ArchiveResetEvents.applesOwed(player);
        return owed <= 0 || player.getInventory().countItem(PerkItems.COSMIC_APPLE.get()) >= owed;
    }

    private static boolean ranksSatisfied(ServerPlayer player) {
        PerkRegistry.bootstrap();
        PerkState state = Perks.state(player);
        int open = openRanks(state, PerkTreeLoader.get(), PerkRegistry::isBuilt);
        if (open <= 0) return true;
        long remaining = remainingCost(PerkRankCost.ranksBought(state), open);
        return covered(remaining, PerkPoints.active(player), heldApplePoints(player));
    }

    /** True when some online player has apples open ({@link CosmicAppleDrops#open}) and still needs one. */
    public static boolean needed(MinecraftServer server) {
        if (server == null || !PerksGate.isOn()) return false;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (CosmicAppleDrops.opensAt(PerkSpend.unlockSpent(player)) && !satisfied(player)) return true;
        }
        return false;
    }

    /** Points in the apples a player carries: inventory, armour, offhand, the cursor, and inside containers. */
    static long heldApplePoints(ServerPlayer player) {
        Inventory inv = player.getInventory();
        long sum = CosmicAppleHoldings.applePoints(player.containerMenu.getCarried());
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            sum += CosmicAppleHoldings.applePoints(inv.getItem(slot));
        }
        return sum;
    }
}
