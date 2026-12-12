package games.brennan.dungeontrain.narrative.reply;

import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.event.PoliticalFilterMirror;
import games.brennan.dungeontrain.event.SharedBookReadMirror;
import games.brennan.dungeontrain.mail.InTransit;
import games.brennan.dungeontrain.narrative.SharedBookPool;
import games.brennan.dungeontrain.net.MailHeldNotifyPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;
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
 * <p>"Held" means the player has had the letter: read it, had it put in their inventory by a mailbox
 * ({@link #markHeld}), or picked it up ({@link #noteObtained}). A letter shot out of a mailbox is only
 * <em>in transit</em> ({@link #markInTransit}) until the player picks it up; if they never do, it is offered
 * again ({@link InTransit#EXPIRY_MS}). Held ids persist on the player's client and come back once per login
 * ({@link #syncHeld}); until they have, the player has no mail ({@link MailLoginGate}).</p>
 *
 * <p>Mail passes the same content filters as replies in loot ({@link MailFilter}). A player's own replies
 * are never their mail (the relay leaves them out). All reads are from memory ({@link ReplyCaches}).</p>
 */
public final class ReplyMail {

    /** One letter as the mailbox lists it. {@code letterId} is the relay pool id, as a string. */
    public record MailLetter(String letterId, String title, String author, long createdAt) {}

    /** The most held ids the server keeps for one player; the oldest go first. */
    static final int MAX_HELD = 20_000;

    private static final Map<UUID, Set<Integer>> HELD = new ConcurrentHashMap<>();
    private static final Map<UUID, InTransit> TRANSIT = new ConcurrentHashMap<>();
    static final MailLoginGate GATE = new MailLoginGate();
    private static final List<Consumer<UUID>> LISTENERS = new CopyOnWriteArrayList<>();

    private ReplyMail() {}

    /** Cheap: any unheld mail for this player right now. Safe to call every second. */
    public static boolean hasUnheldMail(ServerPlayer player) {
        if (player == null || !GATE.open(player.getUUID(), now())) return false;
        View v = view(player);
        for (ReplyBooks.ReplyBook r : ReplyCaches.mail(player.getUUID())) {
            if (v.offerable(r)) return true;
        }
        return false;
    }

    /** This player's unheld mail, oldest first. A snapshot: later changes don't show through. */
    public static List<MailLetter> unheldMailFor(ServerPlayer player) {
        List<MailLetter> out = new ArrayList<>();
        if (player == null || !GATE.open(player.getUUID(), now())) return out;
        View v = view(player);
        for (ReplyBooks.ReplyBook r : ReplyCaches.mail(player.getUUID())) {
            if (!v.offerable(r)) continue;
            out.add(new MailLetter(Integer.toString(r.id()), r.book().title(), r.book().author(), r.ts()));
        }
        return out;
    }

    /** The written book for one letter, tagged like any found community reply. Empty when it may not go. */
    public static ItemStack toBook(MailLetter letter, ServerPlayer player) {
        if (letter == null || player == null) return ItemStack.EMPTY;
        int id = parseId(letter.letterId());
        View v = view(player);
        for (ReplyBooks.ReplyBook r : ReplyCaches.mail(player.getUUID())) {
            if (r.id() == id) return v.allowed(r) ? SharedBookPool.buildStack(r.book()) : ItemStack.EMPTY;
        }
        return ItemStack.EMPTY;
    }

    /** The player has this letter (in their inventory): never offer it again. Idempotent. */
    public static void markHeld(ServerPlayer player, String letterId) {
        int id = parseId(letterId);
        if (player == null || id <= 0) return;
        InTransit t = TRANSIT.get(player.getUUID());
        if (t != null) t.remove(id);
        if (!addHeld(heldSet(player.getUUID()), id, MAX_HELD)) return;
        PacketDistributor.sendToPlayer(player, new MailHeldNotifyPacket(id));
        fireChanged(player.getUUID());
    }

    /** The letter left the mailbox but is not in the player's hands yet: don't offer it while it travels. */
    public static void markInTransit(ServerPlayer player, String letterId) {
        int id = parseId(letterId);
        if (player == null || id <= 0) return;
        TRANSIT.computeIfAbsent(player.getUUID(), k -> new InTransit()).add(id, now());
        fireChanged(player.getUUID());
    }

    /** A community book reached this player by any path: if it is their mail, it is now held. */
    public static void noteObtained(ServerPlayer player, int bookId) {
        if (player == null || bookId <= 0) return;
        InTransit t = TRANSIT.get(player.getUUID());
        boolean travelling = t != null && t.remove(bookId);
        if (travelling || ReplyCaches.isKnownMail(player.getUUID(), bookId)) {
            markHeld(player, Integer.toString(bookId));
        }
    }

    /**
     * The player's client sent its persisted held ids: once per login (later syncs are ignored), and it
     * opens the login gate. Ids past {@link #MAX_HELD} are dropped, oldest first.
     */
    public static void syncHeld(ServerPlayer player, Collection<Integer> ids) {
        if (player == null) return;
        if (!GATE.acceptSync(player.getUUID(), now())) return;
        Set<Integer> set = heldSet(player.getUUID());
        if (ids != null) {
            for (Integer id : ids) {
                if (id != null && id > 0) addHeld(set, id, MAX_HELD);
            }
        }
        fireChanged(player.getUUID());
    }

    /** Letters that travelled too long without being picked up are offered again. Server thread. */
    static void expireTransit(UUID player) {
        InTransit t = TRANSIT.get(player);
        if (t != null && !t.expire(now()).isEmpty()) fireChanged(player);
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

    /** Held ids, for the exclude list. A copy. */
    static Set<Integer> held(UUID player) {
        Set<Integer> s = HELD.get(player);
        if (s == null) return Set.of();
        synchronized (s) {
            return new LinkedHashSet<>(s);
        }
    }

    static boolean inTransit(UUID player, int id) {
        InTransit t = TRANSIT.get(player);
        return t != null && t.contains(id, now());
    }

    /** For {@code /dungeontrain debug mailbox status}. */
    public static String describe(ServerPlayer player) {
        UUID id = player.getUUID();
        InTransit t = TRANSIT.get(id);
        return "gate " + (GATE.synced(id) ? "synced" : GATE.open(id, now()) ? "open (no sync)" : "closed")
            + ", held " + held(id).size() + ", in transit " + (t == null ? 0 : t.size())
            + ", cached " + ReplyCaches.mail(id).size();
    }

    /**
     * Whether the player already has this letter for the exclude list: held, read, or one their filters
     * keep out. (In-transit letters are not: they may come back.)
     */
    static boolean had(ServerPlayer player, ReplyBooks.ReplyBook r) {
        return view(player).hadForGood(r);
    }

    static View view(ServerPlayer player) {
        return new View(player, ContentModeMirror.isKid(player), PoliticalFilterMirror.isEnabled(player));
    }

    /** One player's settings at one moment. */
    record View(ServerPlayer player, boolean kid, boolean politicalFilter) {
        boolean allowed(ReplyBooks.ReplyBook r) {
            return MailFilter.allowed(r.book(), kid, politicalFilter);
        }

        boolean hadForGood(ReplyBooks.ReplyBook r) {
            return isHeld(player, r.id()) || !allowed(r);
        }

        boolean offerable(ReplyBooks.ReplyBook r) {
            return !hadForGood(r) && !inTransit(player.getUUID(), r.id());
        }
    }

    private static boolean isHeld(ServerPlayer player, int id) {
        Set<Integer> held = HELD.get(player.getUUID());
        boolean h;
        if (held == null) {
            h = false;
        } else {
            synchronized (held) {
                h = held.contains(id);
            }
        }
        return h || SharedBookReadMirror.has(player, id);
    }

    private static Set<Integer> heldSet(UUID player) {
        return HELD.computeIfAbsent(player, k -> new LinkedHashSet<>());
    }

    /** Add {@code id} to an insertion-ordered set, dropping the oldest past {@code cap}. True when new. */
    static boolean addHeld(Set<Integer> set, int id, int cap) {
        synchronized (set) {
            if (!set.add(id)) return false;
            Iterator<Integer> it = set.iterator();
            while (set.size() > cap && it.hasNext()) {
                it.next();
                it.remove();
            }
            return true;
        }
    }

    private static int parseId(String letterId) {
        try {
            return letterId == null ? 0 : Integer.parseInt(letterId.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static long now() {
        return System.currentTimeMillis();
    }

    static void login(UUID player) {
        GATE.login(player, now());
    }

    static void forget(UUID player) {
        HELD.remove(player);
        TRANSIT.remove(player);
        GATE.logout(player);
    }

    static void clearAll() {
        HELD.clear();
        TRANSIT.clear();
        GATE.clear();
    }
}
