package games.brennan.dungeontrain.trainperks;

import java.util.Optional;
import java.util.UUID;

/**
 * The answer "Copy and start" on the perks test world button: whose live progress goes into the Test
 * profile, and which live Ender Chest they were shown. Published before the world is made, kept only by a
 * brand-new perks test world, and used once when that player joins it ({@link LiveCopy}), so reopening the
 * world never copies again.
 *
 * <p>Free of client-only imports: the server side of an integrated game reads it.</p>
 */
public final class PendingLiveCopy {

    /** @param chestSlot the Ender Chest slot of the live chest to copy */
    public record Request(UUID player, String chestSlot) {}

    private static Request published;
    private static Request advancements;
    private static Request chest;

    private PendingLiveCopy() {}

    /** What the next new perks test world should copy; null for nothing. */
    public static synchronized void set(Request request) {
        published = request;
    }

    /**
     * A world is loading. Only a brand-new perks test world keeps the published answer; any other drops it,
     * along with whatever the last world never used.
     */
    public static synchronized void worldLoaded(boolean newTestWorld) {
        Request mine = newTestWorld ? published : null;
        published = null;
        advancements = mine;
        chest = mine;
    }

    /** Whether {@code player}'s live advancements are to be copied now. True once. */
    static synchronized boolean takeAdvancements(UUID player) {
        if (advancements == null || !advancements.player().equals(player)) return false;
        advancements = null;
        return true;
    }

    /** The live Ender Chest slot to copy for {@code player} now. Present once. */
    static synchronized Optional<String> takeChest(UUID player) {
        if (chest == null || !chest.player().equals(player)) return Optional.empty();
        String slot = chest.chestSlot();
        chest = null;
        return Optional.of(slot);
    }
}
