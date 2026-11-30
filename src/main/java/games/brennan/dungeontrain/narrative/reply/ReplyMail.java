package games.brennan.dungeontrain.narrative.reply;

import games.brennan.dungeontrain.event.SharedBookReadMirror;
import games.brennan.dungeontrain.narrative.SharedBookPool;
import games.brennan.dungeontrain.net.MailHeldNotifyPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The mailbox's only window onto replies: replies to books a player wrote, that they have not yet held.
 *
 * <p>"Held" means the player has had the letter: read it, taken it out of a mailbox ({@link #markHeld}),
 * or picked it up any other way ({@link #noteObtained}). Held ids persist on the player's client, like
 * their read ids, and come back on login ({@link #syncHeld}), so mail held in one world stays held in
 * the next. A player's own replies are never their mail (the relay leaves them out).</p>
 *
 * <p>All reads are from memory ({@link ReplyCaches}); nothing here touches the network.</p>
 */
public final class ReplyMail {

    /** One letter as the mailbox lists it. {@code letterId} is the relay pool id, as a string. */
    public record MailLetter(String letterId, String title, String author, long createdAt) {}

    private static final Map<UUID, Set<Integer>> HELD = new ConcurrentHashMap<>();
    private static final List<Consumer<UUID>> LISTENERS = new CopyOnWriteArrayList<>();

    private ReplyMail() {}

    /** Cheap: any unheld mail for this player right now. Safe to call every second. */
    public static boolean hasUnheldMail(ServerPlayer player) {
        if (player == null) return false;
        for (ReplyBooks.ReplyBook r : ReplyCaches.mail(player.getUUID())) {
            if (!isHeld(player, r.id())) return true;
        }
        return false;
    }

    /** This player's unheld mail, oldest first. A snapshot: later changes don't show through. */
    public static List<MailLetter> unheldMailFor(ServerPlayer player) {
        List<MailLetter> out = new ArrayList<>();
        if (player == null) return out;
        for (ReplyBooks.ReplyBook r : ReplyCaches.mail(player.getUUID())) {
            if (isHeld(player, r.id())) continue;
            out.add(new MailLetter(Integer.toString(r.id()), r.book().title(), r.book().author(), r.ts()));
        }
        return out;
    }

    /** The written book for one letter, tagged like any found community reply. */
    public static ItemStack toBook(MailLetter letter, ServerPlayer player) {
        if (letter == null || player == null) return ItemStack.EMPTY;
        int id = parseId(letter.letterId());
        for (ReplyBooks.ReplyBook r : ReplyCaches.mail(player.getUUID())) {
            if (r.id() == id) return SharedBookPool.buildStack(r.book());
        }
        return ItemStack.EMPTY;
    }

    /** The player took this letter out of a mailbox: never offer it again. Idempotent. */
    public static void markHeld(ServerPlayer player, String letterId) {
        int id = parseId(letterId);
        if (player == null || id <= 0) return;
        if (!HELD.computeIfAbsent(player.getUUID(), k -> ConcurrentHashMap.newKeySet()).add(id)) return;
        PacketDistributor.sendToPlayer(player, new MailHeldNotifyPacket(id));
        fireChanged(player.getUUID());
    }

    /** A community book reached this player by any path: if it is their mail, it is now held. */
    public static void noteObtained(ServerPlayer player, int bookId) {
        if (player == null) return;
        for (ReplyBooks.ReplyBook r : ReplyCaches.mail(player.getUUID())) {
            if (r.id() == bookId) {
                markHeld(player, Integer.toString(bookId));
                return;
            }
        }
    }

    /** Called when the player's client sends its persisted held ids (login). */
    public static void syncHeld(ServerPlayer player, Collection<Integer> ids) {
        if (player == null || ids == null) return;
        Set<Integer> set = HELD.computeIfAbsent(player.getUUID(), k -> ConcurrentHashMap.newKeySet());
        for (Integer id : ids) {
            if (id != null && id > 0) set.add(id);
        }
        fireChanged(player.getUUID());
    }

    /** Told (on the server thread) whenever a player's unheld mail may have changed. */
    public static void addListener(Consumer<UUID> onMailChanged) {
        if (onMailChanged != null) LISTENERS.add(onMailChanged);
    }

    static void fireChanged(UUID player) {
        for (Consumer<UUID> l : LISTENERS) {
            try {
                l.accept(player);
            } catch (RuntimeException ignored) {
                // a listener's fault must not stop the others
            }
        }
    }

    /** Every letter id this player already has (held or read), for the relay to skip. */
    static Set<Integer> alreadyHas(ServerPlayer player) {
        Set<Integer> out = new java.util.HashSet<>(SharedBookReadMirror.snapshot(player));
        Set<Integer> held = HELD.get(player.getUUID());
        if (held != null) out.addAll(held);
        return out;
    }

    private static boolean isHeld(ServerPlayer player, int id) {
        Set<Integer> held = HELD.get(player.getUUID());
        return (held != null && held.contains(id)) || SharedBookReadMirror.has(player, id);
    }

    private static int parseId(String letterId) {
        try {
            return letterId == null ? 0 : Integer.parseInt(letterId.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static void forget(UUID player) {
        HELD.remove(player);
    }

    static void clearAll() {
        HELD.clear();
    }
}
