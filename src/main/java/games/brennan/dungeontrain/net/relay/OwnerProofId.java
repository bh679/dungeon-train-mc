package games.brennan.dungeontrain.net.relay;

import java.util.regex.Pattern;

/**
 * The only shape of relay sign-in challenge the client will hand to Mojang's session server: eight
 * zeros, then 32 lowercase hex digits (40 characters).
 *
 * <p>A real server's login id is {@code new BigInteger(sha1).toString(16)}: an optional "-", no leading
 * zero, at most 40 digits. A 40-character id that starts with "0" can never be one, so a challenge of this
 * shape can't stand in for someone else's server. Kept in step with the relay's {@code CHALLENGE_RE}
 * ({@code owner-proof.js}).</p>
 *
 * <p>Plain Java with no Minecraft types, so a unit test can load it.</p>
 */
public final class OwnerProofId {

    private static final Pattern SHAPE = Pattern.compile("00000000[0-9a-f]{32}");

    private OwnerProofId() {}

    /** True only for an id of the shape above. Null, empty and anything else are false. */
    public static boolean acceptable(String serverId) {
        return serverId != null && SHAPE.matcher(serverId).matches();
    }
}
