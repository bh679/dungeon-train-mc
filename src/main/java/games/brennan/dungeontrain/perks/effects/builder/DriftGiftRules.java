package games.brennan.dungeontrain.perks.effects.builder;

/**
 * The decisions behind Drift Gift Repaid's fair-play rules, kept free of game types so they can be
 * unit tested: what may be paid for, how much of a gift the per-life cap still covers, what may be
 * placed onto a paid stack, and what happens to a paid stack its payer is found holding.
 */
final class DriftGiftRules {

    /** What to do with a paid stack found in a player's hands or inventory. */
    enum Settle {
        /** Not this player's payout: leave it alone, mark and all. */
        KEEP,
        /** Charge the payer back and clear the mark. */
        CHARGE,
        /** The payer cannot cover it: drop it at their feet, still marked (the floor rule refuses it until they can). */
        DROP
    }

    private DriftGiftRules() {}

    /**
     * Whether a stack offered in the gift slot may be paid for. Never for a stack that is already
     * marked (it was paid once, by anyone), and never for a container that holds anything: its
     * contents could be lifted out of the paid container without touching the mark.
     */
    static boolean payable(boolean alreadyMarked, boolean holdsContents) {
        return !alreadyMarked && !holdsContents;
    }

    /**
     * How many of {@code count} items worth {@code perItem} sixteenths each the per-life cap still
     * pays for, given {@code paidThisLife} of {@code cap} already paid. Zero when nothing is owed.
     */
    static int itemsPayable(long paidThisLife, long cap, int perItem, int count) {
        if (perItem <= 0 || count <= 0) return 0;
        long allowance = Math.max(0, cap - Math.max(0, paidThisLife));
        return (int) Math.min(count, allowance / perItem);
    }

    /** The life total after paying {@code sixteenths}. */
    static long afterPay(long paidThisLife, long sixteenths) {
        return Math.max(0, paidThisLife) + Math.max(0, sixteenths);
    }

    /** The life total after charging {@code sixteenths} back: a returned gift frees its allowance. */
    static long afterCharge(long paidThisLife, long sixteenths) {
        return Math.max(0, Math.max(0, paidThisLife) - Math.max(0, sixteenths));
    }

    /**
     * Whether a stack may be put into a container slot holding a paid stack. Only more of the very
     * same stack (same item, same components, mark included) may go on top; anything else would
     * swap the paid stack out into the cursor, which vanilla does without a take hook.
     */
    static boolean mayPlaceOnto(boolean slotMarked, boolean sameItemAndComponents) {
        return !slotMarked || sameItemAndComponents;
    }

    /**
     * Whether a click on a container slot must be refused outright: a carried container (a bundle)
     * clicked onto a paid stack can scoop it without any slot hook running.
     */
    static boolean refuseClick(boolean slotMarked, boolean carriedIsContainer) {
        return slotMarked && carriedIsContainer;
    }

    /** What to do with a paid stack the player holds. */
    static Settle settle(boolean paidToThisPlayer, boolean canAfford) {
        if (!paidToThisPlayer) return Settle.KEEP;
        return canAfford ? Settle.CHARGE : Settle.DROP;
    }
}
