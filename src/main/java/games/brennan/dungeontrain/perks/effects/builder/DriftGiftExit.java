package games.brennan.dungeontrain.perks.effects.builder;

import net.minecraft.server.level.ServerPlayer;

/**
 * Drift Gift Repaid when a player leaves the server. Vanilla saves a leaving player BEFORE it closes
 * their open menu ({@code PlayerList.remove}: logged-out event, save, then remove and close), and a
 * stopping server saves everyone before it disconnects them. A settle left to the close would charge
 * or drop after the save: a charge never kept, a drop duplicated, a cursor stack lost. So this runs
 * first, from the logged-out and server-stopping hooks: close the menu (the cursor goes back to the
 * inventory and the close hooks settle), settle what is held, then forget the ledger. Vanilla's own
 * close afterwards finds no menu open and does nothing.
 */
final class DriftGiftExit {

    /** What a leaving player offers; a seam so the order can be tested without a server. */
    interface Exiting {
        boolean hasContainerOpen();
        void closeContainer();
        void settleHeld();
        void forgetLedger();
    }

    private DriftGiftExit() {}

    static void settleBeforeSave(Exiting player) {
        if (player.hasContainerOpen()) player.closeContainer();
        player.settleHeld();
        player.forgetLedger();
    }

    static Exiting of(ServerPlayer player) {
        return new Exiting() {
            @Override public boolean hasContainerOpen() { return player.hasContainerOpen(); }
            @Override public void closeContainer() { player.doCloseContainer(); }
            @Override public void settleHeld() { DriftGiftHoldings.settleHeld(player, null); }
            @Override public void forgetLedger() { DriftGiftLedger.forget(player.getUUID()); }
        };
    }
}
