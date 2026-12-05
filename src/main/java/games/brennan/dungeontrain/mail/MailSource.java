package games.brennan.dungeontrain.mail;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Where the mailbox gets a player's mail. The mailbox never stores letters: it asks this, one letter at a
 * time, at the moment it dispenses one. The book Reply feature owns the real mail (reply storage, who may
 * see which reply, what "held" means); {@link ReplyMailSource} passes it through. The dev stub that
 * {@code /dungeontrain debug mailbox mail add} fills stands in for testing.
 */
public interface MailSource {

    /** A letter waiting for a player: {@code letterId} is the source's own id, stable across calls. */
    record MailLetter(String letterId, String title, String author, long createdAt) {}

    /** Does the player have a letter they have not held yet? Polled about once a second: no network. */
    boolean hasUnheldMail(ServerPlayer player);

    /** The player's unheld letters, oldest first. A snapshot. */
    List<MailLetter> unheldMailFor(ServerPlayer player);

    /** The written book for one letter. */
    ItemStack toBook(MailLetter letter, ServerPlayer player);

    /** The player has the letter (it went into their inventory, or they picked it up): never offer it again. Idempotent. */
    void markHeld(ServerPlayer player, String letterId);

    /**
     * The letter left the mailbox as an item, not yet picked up: don't offer it while it travels. A
     * source that cannot tell when its letters are picked up treats this as held.
     */
    default void markInTransit(ServerPlayer player, String letterId) {
        markHeld(player, letterId);
    }

    /**
     * Whether {@code letterId} is one of this source's letters. Only consulted for sources added with
     * {@code MailSources.addExtra}, which must claim a prefix no other source uses.
     */
    default boolean owns(String letterId) {
        return false;
    }
}
