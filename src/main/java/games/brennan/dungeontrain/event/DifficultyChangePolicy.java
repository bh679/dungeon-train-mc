package games.brennan.dungeontrain.event;

/**
 * What a request to change the world's difficulty does. The rule: a difficulty change never applies
 * to the run in progress; it only takes effect for the next run.
 *
 * <ul>
 *   <li><b>Integrated server, its host:</b> {@link Outcome#PROMPT}. In a run world the prompt only
 *       offers "Save for next run" and "Abandon run &amp; restart now"; the Train Editor, which is not a
 *       run, may still change in place.</li>
 *   <li><b>Integrated server, anyone else</b> (a LAN guest, a command block, a function):
 *       {@link Outcome#REFUSE}. The next run is the host's next world, which only the host makes.</li>
 *   <li><b>Dedicated server, a player</b> (an op): {@link Outcome#PROMPT}, whose yes queues the change.</li>
 *   <li><b>Dedicated server, no player</b> (console, command block, function):
 *       {@link Outcome#QUEUE_RESTART} straight away. A dedicated server's next run starts at its next
 *       restart, when vanilla re-applies {@code server.properties}' difficulty.</li>
 * </ul>
 */
public final class DifficultyChangePolicy {

    /** The answer to one difficulty change request. */
    public enum Outcome {
        /** Ask the player (singleplayer choices, or "Change at next restart" on a server). */
        PROMPT,
        /** Write it into {@code server.properties} for the next restart; the live world keeps its own. */
        QUEUE_RESTART,
        /** Nothing changes; tell whoever asked that only the host can, for their next run. */
        REFUSE
    }

    private DifficultyChangePolicy() {}

    /**
     * @param dedicated  is this a dedicated server
     * @param hasPlayer  did a player ask (false for console, command blocks, functions, other mods)
     * @param isHost     is that player the integrated server's singleplayer owner (ignored when dedicated)
     */
    public static Outcome decide(boolean dedicated, boolean hasPlayer, boolean isHost) {
        if (dedicated) {
            return hasPlayer ? Outcome.PROMPT : Outcome.QUEUE_RESTART;
        }
        return hasPlayer && isHost ? Outcome.PROMPT : Outcome.REFUSE;
    }
}
