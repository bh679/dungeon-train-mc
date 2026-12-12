package games.brennan.dungeontrain.mail;

import games.brennan.dungeontrain.narrative.BookFactory;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A stand-in {@link MailSource} for testing the mailbox before the book Reply feature exists: dev builds
 * only, filled by {@code /dungeontrain debug mailbox mail add <n>}, kept in memory (gone on restart).
 */
public final class DevStubMailSource implements MailSource {

    public static final DevStubMailSource INSTANCE = new DevStubMailSource();

    private final Map<UUID, List<MailLetter>> unheld = new ConcurrentHashMap<>();
    private final AtomicLong next = new AtomicLong(1);

    private DevStubMailSource() {}

    /** Queue {@code count} made-up replies for the player. */
    public void add(UUID player, int count) {
        List<MailLetter> mine = unheld.computeIfAbsent(player, k -> new ArrayList<>());
        synchronized (mine) {
            for (int i = 0; i < count; i++) {
                long n = next.getAndIncrement();
                mine.add(new MailLetter("stub-" + n, "Re:\"Test Letter\" " + n, "Mail Tester", n));
            }
        }
    }

    public void clear(UUID player) {
        unheld.remove(player);
    }

    public int count(UUID player) {
        List<MailLetter> mine = unheld.get(player);
        if (mine == null) return 0;
        synchronized (mine) {
            return mine.size();
        }
    }

    @Override
    public boolean hasUnheldMail(ServerPlayer player) {
        return count(player.getUUID()) > 0;
    }

    @Override
    public List<MailLetter> unheldMailFor(ServerPlayer player) {
        List<MailLetter> mine = unheld.get(player.getUUID());
        if (mine == null) return List.of();
        synchronized (mine) {
            return List.copyOf(mine);
        }
    }

    @Override
    public ItemStack toBook(MailLetter letter, ServerPlayer player) {
        return BookFactory.buildPlainBook(letter.title(), letter.author(),
            List.of("A test letter (" + letter.letterId() + ") for " + player.getGameProfile().getName() + "."));
    }

    @Override
    public void markHeld(ServerPlayer player, String letterId) {
        List<MailLetter> mine = unheld.get(player.getUUID());
        if (mine == null) return;
        synchronized (mine) {
            mine.removeIf(l -> l.letterId().equals(letterId));
        }
    }
}
