package games.brennan.dungeontrain.mail;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;

/**
 * The one {@link MailSource} the mailbox reads: {@link ReplyMailSource} (replies to the player's books),
 * registered at every server start; in a dev build {@code /dungeontrain debug mailbox mail add} swaps in
 * {@link DevStubMailSource} until the next start.
 * Every call is guarded: a source that throws is logged and treated as "no mail", so a bug there never
 * breaks a player's tick.
 */
public final class MailSources {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static volatile MailSource source;

    private MailSources() {}

    /** The book Reply feature's source (or the dev stub). Replaces any earlier one. */
    public static void register(MailSource mail) {
        source = mail;
        LOGGER.info("[DT-Mailbox] mail source: {}", mail == null ? "none" : mail.getClass().getSimpleName());
    }

    public static Optional<MailSource> current() {
        return Optional.ofNullable(source);
    }

    public static boolean hasUnheldMail(ServerPlayer player) {
        MailSource s = source;
        if (s == null) return false;
        try {
            return s.hasUnheldMail(player);
        } catch (RuntimeException e) {
            LOGGER.warn("[DT-Mailbox] hasUnheldMail failed for {}", player.getGameProfile().getName(), e);
            return false;
        }
    }

    /** The oldest unheld letter, if any. */
    public static Optional<MailSource.MailLetter> next(ServerPlayer player) {
        MailSource s = source;
        if (s == null) return Optional.empty();
        try {
            List<MailSource.MailLetter> mail = s.unheldMailFor(player);
            return mail == null || mail.isEmpty() ? Optional.empty() : Optional.of(mail.get(0));
        } catch (RuntimeException e) {
            LOGGER.warn("[DT-Mailbox] unheldMailFor failed for {}", player.getGameProfile().getName(), e);
            return Optional.empty();
        }
    }

    /**
     * Take one letter out: the book, already marked held. Empty when there is none, or the source failed
     * (then nothing is marked, so the letter is offered again).
     */
    public static Optional<ItemStack> take(ServerPlayer player) {
        MailSource s = source;
        Optional<MailSource.MailLetter> letter = next(player);
        if (s == null || letter.isEmpty()) return Optional.empty();
        try {
            ItemStack book = s.toBook(letter.get(), player);
            if (book == null || book.isEmpty()) return Optional.empty();
            s.markHeld(player, letter.get().letterId());
            return Optional.of(book);
        } catch (RuntimeException e) {
            LOGGER.warn("[DT-Mailbox] could not take letter {} for {}", letter.get().letterId(),
                player.getGameProfile().getName(), e);
            return Optional.empty();
        }
    }
}
