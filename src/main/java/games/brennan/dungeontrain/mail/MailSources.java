package games.brennan.dungeontrain.mail;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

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

    /**
     * Sources that serve alongside the main one for the whole server's life (Duel Note letters). Each
     * claims its own letters by id ({@link MailSource#owns}); the main source gets every other id.
     */
    private static final List<MailSource> EXTRAS = new CopyOnWriteArrayList<>();

    private MailSources() {}

    /** The book Reply feature's source (or the dev stub). Replaces any earlier one. */
    public static void register(MailSource mail) {
        source = mail;
        LOGGER.info("[DT-Mailbox] mail source: {}", mail == null ? "none" : mail.getClass().getSimpleName());
    }

    /** Add a source that serves next to the main one. Idempotent. */
    public static void addExtra(MailSource mail) {
        if (mail != null && !EXTRAS.contains(mail)) EXTRAS.add(mail);
    }

    /** Every source, main first. */
    private static List<MailSource> all() {
        List<MailSource> out = new ArrayList<>(EXTRAS.size() + 1);
        MailSource s = source;
        if (s != null) out.add(s);
        out.addAll(EXTRAS);
        return out;
    }

    /** The source a letter id belongs to: an extra that claims it, else the main one. */
    private static MailSource ownerOf(String letterId) {
        for (MailSource extra : EXTRAS) {
            if (extra.owns(letterId)) return extra;
        }
        return source;
    }

    public static Optional<MailSource> current() {
        return Optional.ofNullable(source);
    }

    public static boolean hasUnheldMail(ServerPlayer player) {
        for (MailSource s : all()) {
            try {
                if (s.hasUnheldMail(player)) return true;
            } catch (RuntimeException e) {
                LOGGER.warn("[DT-Mailbox] hasUnheldMail failed for {}", player.getGameProfile().getName(), e);
            }
        }
        return false;
    }

    /** The oldest unheld letter, if any. */
    public static Optional<MailSource.MailLetter> next(ServerPlayer player) {
        List<MailSource.MailLetter> mail = new ArrayList<>();
        for (MailSource s : all()) {
            try {
                List<MailSource.MailLetter> some = s.unheldMailFor(player);
                if (some != null && !some.isEmpty()) mail.add(some.get(0));
            } catch (RuntimeException e) {
                LOGGER.warn("[DT-Mailbox] unheldMailFor failed for {}", player.getGameProfile().getName(), e);
            }
        }
        return mail.stream().min(Comparator.comparingLong(MailSource.MailLetter::createdAt));
    }

    /** A letter taken out of the source: its id and its book. Not yet held or in transit. */
    public record Taken(String letterId, ItemStack book) {}

    /**
     * Take one letter out: its book, NOT yet marked. The caller marks it {@link #held} once the owner has
     * it, or {@link #inTransit} once it is out as an item. Empty when there is none, or the source failed.
     */
    public static Optional<Taken> take(ServerPlayer player) {
        Optional<MailSource.MailLetter> letter = next(player);
        MailSource s = letter.isEmpty() ? null : ownerOf(letter.get().letterId());
        if (s == null || letter.isEmpty()) return Optional.empty();
        try {
            ItemStack book = s.toBook(letter.get(), player);
            if (book == null || book.isEmpty()) return Optional.empty();
            return Optional.of(new Taken(letter.get().letterId(), book));
        } catch (RuntimeException e) {
            LOGGER.warn("[DT-Mailbox] could not take letter {} for {}", letter.get().letterId(),
                player.getGameProfile().getName(), e);
            return Optional.empty();
        }
    }

    /** The owner has the letter now. */
    public static void held(ServerPlayer player, String letterId) {
        MailSource s = ownerOf(letterId);
        if (s == null) return;
        try {
            s.markHeld(player, letterId);
        } catch (RuntimeException e) {
            LOGGER.warn("[DT-Mailbox] markHeld failed for {}", player.getGameProfile().getName(), e);
        }
    }

    /** The letter is out as an item, for the owner to pick up. */
    public static void inTransit(ServerPlayer player, String letterId) {
        MailSource s = ownerOf(letterId);
        if (s == null) return;
        try {
            s.markInTransit(player, letterId);
        } catch (RuntimeException e) {
            LOGGER.warn("[DT-Mailbox] markInTransit failed for {}", player.getGameProfile().getName(), e);
        }
    }
}
