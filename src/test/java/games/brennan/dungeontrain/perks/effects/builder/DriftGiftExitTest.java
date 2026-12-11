package games.brennan.dungeontrain.perks.effects.builder;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A leaving player is settled before vanilla saves them, exactly once. {@link Fake} replays vanilla's
 * removal order: the logged-out hook, then the save, then the close of any menu still open (whose
 * close hook settles too).
 */
class DriftGiftExitTest {

    private static final class Fake implements DriftGiftExit.Exiting {
        final List<String> log = new ArrayList<>();
        boolean open;
        boolean saved;

        Fake(boolean open) { this.open = open; }

        @Override public boolean hasContainerOpen() { return open; }
        @Override public void closeContainer() { open = false; log.add("close"); settleHeld(); }
        @Override public void settleHeld() { log.add(saved ? "settle-after-save" : "settle"); }
        @Override public void forgetLedger() { log.add("forget"); }

        /** Vanilla PlayerList.remove after the logged-out hook: save, then close what is open. */
        void vanillaSaveThenRemove() {
            saved = true;
            log.add("save");
            if (open) closeContainer();
        }
    }

    @Test
    void openMenuIsClosedAndSettledBeforeTheSave() {
        Fake p = new Fake(true);
        DriftGiftExit.settleBeforeSave(p);
        p.vanillaSaveThenRemove();
        assertEquals(List.of("close", "settle", "settle", "forget", "save"), p.log);
    }

    @Test
    void nothingSettlesAfterTheSave() {
        Fake p = new Fake(true);
        DriftGiftExit.settleBeforeSave(p);
        p.vanillaSaveThenRemove();
        assertEquals(false, p.log.contains("settle-after-save"));
    }

    @Test
    void noMenuOpenStillSettlesAndForgets() {
        Fake p = new Fake(false);
        DriftGiftExit.settleBeforeSave(p);
        p.vanillaSaveThenRemove();
        assertEquals(List.of("settle", "forget", "save"), p.log);
    }

    @Test
    void ledgerIsForgottenAfterTheSettleNotBefore() {
        Fake p = new Fake(true);
        DriftGiftExit.settleBeforeSave(p);
        assertEquals("forget", p.log.get(p.log.size() - 1));
    }

    @Test
    void serverStopClearsEveryBalance() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        DriftGiftLedger.setBalance(a, 5);
        DriftGiftLedger.setBalance(b, 9);
        DriftGiftLedger.clearAll();
        assertEquals(0, DriftGiftLedger.balance(a));
        assertEquals(0, DriftGiftLedger.balance(b));
    }
}
