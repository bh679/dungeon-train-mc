package games.brennan.dungeontrain.mail;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Where the mailbox gets a player's mail. The mailbox never stores letters: it asks this, one letter at a
 * time, at the moment it dispenses one. The book Reply feature owns the real source (reply storage, who may
 * see which reply, what "held" means) and registers it with {@link MailSources#register}; until then
 * {@link MailSources} has nothing, or the dev stub that {@code /dungeontrain debug mailbox mail add} fills.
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

    /** The letter left the mailbox for this player: never offer it again. Idempotent. */
    void markHeld(ServerPlayer player, String letterId);
}
