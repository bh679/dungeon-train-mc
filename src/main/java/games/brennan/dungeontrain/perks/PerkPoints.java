package games.brennan.dungeontrain.perks;

import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.server.level.ServerPlayer;

/**
 * The two perk currencies.
 *
 * <ul>
 *   <li><b>Unlock points</b> come from advancements and keep forever. Derived, see
 *       {@link UnlockPointLedger}; the earned total is cached in {@code PERK_UNLOCK_EARNED}.</li>
 *   <li><b>Active points</b> come from eating cosmic apples and last one life:
 *       {@code PERK_ACTIVE_POINTS} is not {@code copyOnDeath}, and respawn clears it explicitly.</li>
 * </ul>
 */
public final class PerkPoints {

    /** The balance an unlimited player is kept at: enough to show, never run out. */
    public static final int UNLIMITED_BALANCE = 999;

    private PerkPoints() {}

    public static boolean isUnlimited(ServerPlayer player) {
        return player.getData(ModDataAttachments.PERK_UNLIMITED_POINTS.get());
    }

    /** Free Play test aid: on fills the balance and keeps it full; off empties it. */
    public static void setUnlimited(ServerPlayer player, boolean unlimited) {
        player.setData(ModDataAttachments.PERK_UNLIMITED_POINTS.get(), unlimited);
        setActive(player, unlimited ? UNLIMITED_BALANCE : 0);
    }

    public static int unlockEarned(ServerPlayer player) {
        return player.getData(ModDataAttachments.PERK_UNLOCK_EARNED.get());
    }

    public static int unlockAvailable(ServerPlayer player) {
        return UnlockPointLedger.available(unlockEarned(player), PerkSpend.unlockSpent(player));
    }

    public static int active(ServerPlayer player) {
        return player.getData(ModDataAttachments.PERK_ACTIVE_POINTS.get());
    }

    /** Set the balance outright: a difficulty swap bringing back what was parked. */
    static void setActive(ServerPlayer player, int amount) {
        player.setData(ModDataAttachments.PERK_ACTIVE_POINTS.get(), Math.max(0, amount));
    }

    public static void addActive(ServerPlayer player, int amount) {
        player.setData(ModDataAttachments.PERK_ACTIVE_POINTS.get(), active(player) + amount);
    }

    /** Spends active points; false (and nothing spent) when the player has too few. */
    public static boolean spendActive(ServerPlayer player, int amount) {
        int have = active(player);
        if (amount < 0 || have < amount) return false;
        player.setData(ModDataAttachments.PERK_ACTIVE_POINTS.get(), afterSpend(have, amount, isUnlimited(player)));
        return true;
    }

    /**
     * Free Play test aid: takes every active point out of every perk and puts what those ranks cost
     * back in the balance. Unlock levels stay. Returns the points given back.
     */
    public static int refundAll(ServerPlayer player) {
        int refund = PerkRankCost.totalCost(PerkRankCost.ranksBought(Perks.state(player)));
        Perks.clearActive(player);
        int balance = active(player) + refund;
        setActive(player, isUnlimited(player) ? Math.max(balance, UNLIMITED_BALANCE) : balance);
        return refund;
    }

    /** A new life: active points (and the ranks they bought, once the foundation lands) are gone. */
    public static void resetForNewLife(ServerPlayer player) {
        player.setData(ModDataAttachments.PERK_ACTIVE_POINTS.get(), newLifeBalance(isUnlimited(player)));
    }

    /** The balance after a spend that {@code have} covers. */
    static int afterSpend(int have, int amount, boolean unlimited) {
        return unlimited ? Math.max(have, UNLIMITED_BALANCE) : have - amount;
    }

    static int newLifeBalance(boolean unlimited) {
        return unlimited ? UNLIMITED_BALANCE : 0;
    }
}
