package games.brennan.dungeontrain.mail;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The mailbox's {@link MailSource}s, read in a fixed order: first {@link NoteStoryMailSource} (the stories
 * of the player's own Death Notes and Love Notes), then {@link DuelLetterMailSource} (duels fought against
 * the player's echoes), then {@link ReplyMailSource} (replies to the player's books). Both are registered at every server start; in a dev build
 * {@code /dungeontrain debug mailbox mail add} swaps {@link DevStubMailSource} into the reply slot until
 * the next start. Letter ids are each source's own and don't collide: held and in-transit marks go to
 * both slots and each ignores ids that are not its own.
 * Every call is guarded: a source that throws is logged and treated as "no mail", so a bug there never
 * breaks a player's tick.
 */
public final class MailSources {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Letters of one source whose book came back empty, skipped in a row before giving up on it. */
    private static final int MAX_EMPTY_BOOKS = 8;

    private static volatile MailSource notes;
    private static volatile MailSource duels;
    private static volatile MailSource source;

    private MailSources() {}

    /** The reply slot: the book Reply feature's source (or the dev stub). Replaces any earlier one. */
    public static void register(MailSource mail) {
        source = mail;
        LOGGER.info("[DT-Mailbox] mail source: {}", mail == null ? "none" : mail.getClass().getSimpleName());
    }

    /** The note-story slot, read before the reply slot. Replaces any earlier one. */
    public static void registerNotes(MailSource mail) {
        notes = mail;
        LOGGER.info("[DT-Mailbox] note mail source: {}", mail == null ? "none" : mail.getClass().getSimpleName());
    }

    /** The duel-letter slot, read after note stories and before replies. Replaces any earlier one. */
    public static void registerDuels(MailSource mail) {
        duels = mail;
        LOGGER.info("[DT-Mailbox] duel mail source: {}", mail == null ? "none" : mail.getClass().getSimpleName());
    }

    /** The reply slot's source. */
    public static Optional<MailSource> current() {
        return Optional.ofNullable(source);
    }

    /** Every slot, in reading order; absent ones left out. */
    private static List<MailSource> slots() {
        List<MailSource> out = new ArrayList<>(3);
        for (MailSource m : new MailSource[] {notes, duels, source}) if (m != null) out.add(m);
        return out;
    }

    public static boolean hasUnheldMail(ServerPlayer player) {
        for (MailSource s : slots()) {
            try {
                if (s.hasUnheldMail(player)) return true;
            } catch (RuntimeException e) {
                LOGGER.warn("[DT-Mailbox] hasUnheldMail failed for {}", name(player), e);
            }
        }
        return false;
    }

    /** The next unheld letter: a note story first, then a duel letter, else the oldest reply. */
    public static Optional<MailSource.MailLetter> next(ServerPlayer player) {
        for (MailSource s : slots()) {
            Optional<MailSource.MailLetter> letter = first(s, player);
            if (letter.isPresent()) return letter;
        }
        return Optional.empty();
    }

    private static Optional<MailSource.MailLetter> first(MailSource s, ServerPlayer player) {
        try {
            List<MailSource.MailLetter> mail = s.unheldMailFor(player);
            return mail == null || mail.isEmpty() ? Optional.empty() : Optional.of(mail.get(0));
        } catch (RuntimeException e) {
            LOGGER.warn("[DT-Mailbox] unheldMailFor failed for {}", name(player), e);
            return Optional.empty();
        }
    }

    /** A letter taken out of the source: its id and its book. Not yet held or in transit. */
    public record Taken(String letterId, ItemStack book) {}

    /**
     * Take one letter out: its book, NOT yet marked. The caller marks it {@link #held} once the owner has
     * it, or {@link #inTransit} once it is out as an item. A letter whose book comes back empty is passed
     * over for the next one. Empty when there is none, or the sources failed.
     */
    public static Optional<Taken> take(ServerPlayer player) {
        for (MailSource s : slots()) {
            for (int i = 0; i < MAX_EMPTY_BOOKS; i++) {
                Optional<MailSource.MailLetter> letter = first(s, player);
                if (letter.isEmpty()) break;
                Optional<Taken> taken = book(s, letter.get(), player);
                if (taken.isPresent()) return taken;
                if (first(s, player).map(l -> l.letterId().equals(letter.get().letterId())).orElse(true)) break;
            }
        }
        return Optional.empty();
    }

    private static Optional<Taken> book(MailSource s, MailSource.MailLetter letter, ServerPlayer player) {
        try {
            ItemStack book = s.toBook(letter, player);
            if (book == null || book.isEmpty()) return Optional.empty();
            return Optional.of(new Taken(letter.letterId(), book));
        } catch (RuntimeException e) {
            LOGGER.warn("[DT-Mailbox] could not take letter {} for {}", letter.letterId(), name(player), e);
            return Optional.empty();
        }
    }

    /** The owner has the letter now. */
    public static void held(ServerPlayer player, String letterId) {
        for (MailSource s : slots()) {
            try {
                s.markHeld(player, letterId);
            } catch (RuntimeException e) {
                LOGGER.warn("[DT-Mailbox] markHeld failed for {}", name(player), e);
            }
        }
    }

    /** The letter is out as an item, for the owner to pick up. */
    public static void inTransit(ServerPlayer player, String letterId) {
        for (MailSource s : slots()) {
            try {
                s.markInTransit(player, letterId);
            } catch (RuntimeException e) {
                LOGGER.warn("[DT-Mailbox] markInTransit failed for {}", name(player), e);
            }
        }
    }

    private static String name(ServerPlayer player) {
        return player == null ? "?" : player.getGameProfile().getName();
    }
}
