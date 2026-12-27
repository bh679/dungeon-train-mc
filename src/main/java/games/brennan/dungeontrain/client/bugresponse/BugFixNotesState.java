package games.brennan.dungeontrain.client.bugresponse;

import net.minecraft.client.Minecraft;

/**
 * What this client last heard from the relay about the player's "Bug fix messages" switch: a cache over
 * {@link BugFixNotesClient}, shaped like {@code DonationPrefsState}. The Account tab draws from here and
 * re-draws when an answer lands.
 *
 * <p>Render thread only: requests resolve off-thread and hop back with {@code Minecraft#execute} before
 * touching any field or running {@code onChange}.</p>
 */
public final class BugFixNotesState {

    /** Still asking, an answer, or the relay couldn't be reached. */
    public enum Phase { LOADING, READY, FAILED }

    private static Phase phase = Phase.LOADING;
    /** The last good answer; on until the relay says otherwise. Read it only when {@link Phase#READY}. */
    private static boolean notes = true;
    /** The last change failed and was put back; the tab says so until the next good answer. */
    private static boolean saveFailed = false;
    private static boolean inFlight = false;

    private BugFixNotesState() {}

    public static Phase phase() {
        return phase;
    }

    public static boolean notes() {
        return notes;
    }

    public static boolean saveFailed() {
        return saveFailed;
    }

    /** Ask the relay again, then run {@code onChange} on the render thread. One request at a time. */
    public static void refresh(Runnable onChange) {
        if (inFlight) return;
        inFlight = true;
        if (phase == Phase.FAILED) phase = Phase.LOADING;
        BugFixNotesClient.get().whenComplete((p, err) -> Minecraft.getInstance().execute(() -> {
            inFlight = false;
            if (err == null && p != null && p.ok()) {
                accept(p);
            } else if (phase != Phase.READY) {
                phase = Phase.FAILED; // keep a previous answer on screen through a blip
            }
            onChange.run();
        }));
    }

    public static void set(boolean on, Runnable onChange) {
        BugFixNotesClient.set(on).whenComplete((p, err) -> Minecraft.getInstance().execute(() -> {
            if (err == null && p != null && p.ok()) {
                accept(p);
            } else {
                saveFailed = true; // the row rebuilds from the unchanged answer, so the click is undone
            }
            onChange.run();
        }));
    }

    private static void accept(BugFixNotesClient.Prefs p) {
        notes = p.notes();
        phase = Phase.READY;
        saveFailed = false;
    }
}
