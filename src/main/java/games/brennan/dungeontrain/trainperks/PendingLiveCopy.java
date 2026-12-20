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

    /**
     * @param chestSlot the Ender Chest slot of the live chest to copy
     * @param rehearse  also clear everything else Test remembers first ({@link LaunchRehearsal})
     */
    public record Request(UUID player, String chestSlot, boolean rehearse) {
        public Request(UUID player, String chestSlot) {
            this(player, chestSlot, false);
        }

        public Request asRehearsal() {
            return new Request(player, chestSlot, true);
        }
    }

    private static Request published;
    private static Request advancements;
    private static Request chest;
    private static Request rehearsal;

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
        rehearsal = mine != null && mine.rehearse() ? mine : null;
    }

    /**
     * Whose launch this new test world rehearses. Present once, as the world loads; it covers the
     * advancements too, so {@link #takeAdvancements} is then false.
     */
    static synchronized Optional<UUID> takeRehearsal() {
        if (rehearsal == null) return Optional.empty();
        UUID player = rehearsal.player();
        rehearsal = null;
        advancements = null;
        return Optional.of(player);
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
