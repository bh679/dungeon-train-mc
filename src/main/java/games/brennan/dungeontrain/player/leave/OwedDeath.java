package games.brennan.dungeontrain.player.leave;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The death a player owes for a body killed while they were away: when it counts as paid, and what
 * really killed the body, for the death report.
 */
public final class OwedDeath {

    /** Message id of the damage the owed death is dealt with. */
    public static final String MSG_ID = "dungeontrain.killed_while_away";

    /** Player id to the message id of the damage that killed their body. In memory, for the death's own tick. */
    private static final Map<UUID, String> CAUSES = new ConcurrentHashMap<>();

    private OwedDeath() {}

    /**
     * Is the debt settled after one attempt? Only when the player is dead, or the damage landed and
     * something they carry saved them (a totem). Damage that was refused settles nothing.
     */
    public static boolean paid(boolean damageLanded, boolean alive) {
        return !alive || damageLanded;
    }

    /** Remember what killed {@code player}'s body, just before the owed death is dealt. */
    public static void remember(UUID player, String causeMsgId) {
        if (causeMsgId == null || causeMsgId.isEmpty()) {
            CAUSES.remove(player);
        } else {
            CAUSES.put(player, causeMsgId);
        }
    }

    public static void forget(UUID player) {
        CAUSES.remove(player);
    }

    public static void clear() {
        CAUSES.clear();
    }

    /** The message id a death should be read as: the body's own cause for an owed death, else {@code msgId}. */
    public static String realCause(UUID player, String msgId) {
        if (!MSG_ID.equals(msgId)) return msgId;
        return Optional.ofNullable(CAUSES.get(player)).orElse(msgId);
    }
}
