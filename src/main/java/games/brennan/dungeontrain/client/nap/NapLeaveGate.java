package games.brennan.dungeontrain.client.nap;

/**
 * What the nap prompt's Main Menu does. A player the relay has a backup of leaves at once; one it
 * doesn't is asked to confirm first. While a backup is on its way the press waits for it, at most
 * {@value #WAIT_MS} ms. Pure.
 */
final class NapLeaveGate {

    /** How long a Main Menu press waits for the relay before asking instead. */
    static final long WAIT_MS = 3000L;

    enum Step { LEAVE, WAIT, CONFIRM }

    private NapLeaveGate() {}

    static Step step(boolean backedUp, boolean backingUp, long waitedMs) {
        if (backedUp) return Step.LEAVE;
        return backingUp && waitedMs < WAIT_MS ? Step.WAIT : Step.CONFIRM;
    }
}
