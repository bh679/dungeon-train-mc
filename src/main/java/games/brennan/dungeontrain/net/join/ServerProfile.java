package games.brennan.dungeontrain.net.join;

import games.brennan.dungeontrain.config.ContentMode;

/**
 * What a server tells a joining client about itself before the client enters the world: which server
 * it is, whether it uses the internet, and whether it is an Adult or a Kid server.
 *
 * @param serverId stable per world, so a client can remember it accepted this server
 */
public record ServerProfile(String serverId, boolean internet, ContentMode mode) {

    static final int MAX_ID_LENGTH = 64;

    public ServerProfile {
        serverId = cleanId(serverId);
        mode = mode == null ? ContentMode.ADULT : mode;
    }

    /** Letters, digits and dashes only, capped: the id is a file key on the client. */
    static String cleanId(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.length() && out.length() < MAX_ID_LENGTH; i++) {
            char c = raw.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-') {
                out.append(c);
            }
        }
        return out.toString();
    }
}
