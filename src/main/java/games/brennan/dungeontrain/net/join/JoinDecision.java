package games.brennan.dungeontrain.net.join;

import games.brennan.dungeontrain.config.ContentMode;

/**
 * What a client does with a server's {@link ServerProfile}, and what the server accepts back. Pure, so
 * the whole table is unit-tested.
 *
 * <ul>
 *   <li>A server is for one mode. A player in the other mode cannot join, in either direction.</li>
 *   <li>Joining a server that uses the internet is agreeing to that. A player whose own setting is off
 *       is asked once per server; a player whose setting is on is not asked.</li>
 *   <li>A server that does not use the internet asks nothing.</li>
 * </ul>
 */
public enum JoinDecision {
    /** Enter the world. */
    JOIN,
    /** The server uses the internet and this player has not agreed to it: show the join card. */
    ASK_INTERNET,
    /** The server is for the other mode: show the "can't join" card. */
    BLOCK_MODE;

    /**
     * @param storedGrant    the player's own stored internet answer is "on"
     * @param acceptedBefore the player accepted this server's internet use on an earlier join
     */
    public static JoinDecision decide(ServerProfile server, ContentMode mine, boolean storedGrant,
                                      boolean acceptedBefore) {
        if (server.mode() != mine) return BLOCK_MODE;
        if (server.internet() && !storedGrant && !acceptedBefore) return ASK_INTERNET;
        return JOIN;
    }

    /** The server's own check of a client's answer: the same mode, and its internet use accepted. */
    public static boolean serverAccepts(ServerProfile server, ContentMode clientMode, boolean accepted) {
        return clientMode != null && server.mode() == clientMode && (!server.internet() || accepted);
    }
}
