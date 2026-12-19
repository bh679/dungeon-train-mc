package games.brennan.dungeontrain.client.nap;

/**
 * What a press that wants to leave does on the nap prompt: its Main Menu, or the confirmation's Try Save.
 * A player the relay has a backup of leaves at once. While one is on its way the press waits for it, up
 * to a limit; with none coming, or past the limit, the player is asked. Pure.
 */
final class NapLeaveGate {

    /** How long Main Menu waits for the relay before asking instead. */
    static final long MAIN_MENU_WAIT_MS = 3000L;
    /** How long Try Save waits: the player asked for it, so a slow relay gets longer. */
    static final long TRY_SAVE_WAIT_MS = 10000L;

    enum Step { LEAVE, WAIT, CONFIRM }

    private NapLeaveGate() {}

    static Step step(boolean backedUp, boolean backupPending, long waitedMs, long limitMs) {
        if (backedUp) return Step.LEAVE;
        return backupPending && waitedMs < limitMs ? Step.WAIT : Step.CONFIRM;
    }
}
