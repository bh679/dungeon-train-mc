package games.brennan.dungeontrain.market;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * The unproven-account secrets players' own clients handed this server ({@code net/MarketKeyPacket}),
 * by 32-hex uuid. The relay issues one to a client that proves (through Mojang) that it is that uuid,
 * and from then on refuses that unproven account's requests without it; the server sends it with every
 * request it makes as that player ({@link MarketAccount.Account#body}). Memory only: the client sends it
 * again on every login. A player whose client never sends one (an offline account, an offline-mode
 * server where the uuid isn't the Mojang one) trades as before, unkeyed.
 */
public final class MarketKeys {

    private static final Pattern SECRET = Pattern.compile("[0-9a-f]{64}");
    private static final Map<String, String> KEYS = new ConcurrentHashMap<>();

    private MarketKeys() {}

    /** Remember {@code secret} for {@code uuid32}; anything that isn't a well-formed secret is ignored. */
    public static void put(String uuid32, String secret) {
        if (uuid32 == null || secret == null || !SECRET.matcher(secret).matches()) return;
        KEYS.put(uuid32, secret);
    }

    public static Optional<String> get(String uuid32) {
        return Optional.ofNullable(KEYS.get(uuid32));
    }

    /** Well-formed as a secret (64 lowercase hex). Pure. */
    public static boolean wellFormed(String secret) {
        return secret != null && SECRET.matcher(secret).matches();
    }

    static void clear() {
        KEYS.clear();
    }
}
