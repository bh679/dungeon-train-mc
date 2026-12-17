package games.brennan.dungeontrain.mail;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.discord.WorldInfoReporter;
import games.brennan.dungeontrain.narrative.FlowerTributeBook;
import games.brennan.dungeontrain.narrative.FlowerTributePool;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

import java.util.List;
import java.util.OptionalInt;

/**
 * The flowers planted in the Live chat for a player who died there, as mail: one book per death, letter id
 * {@code flowers-<id>}, out of {@link FlowerTributePool}. Written when it is taken out of the mailbox, so a flower
 * planted while it waited is in it. Once it has left the mailbox it is never offered again.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class FlowerTributeMailSource implements MailSource {

    public static final FlowerTributeMailSource INSTANCE = new FlowerTributeMailSource();

    static final String PREFIX = "flowers-";

    private FlowerTributeMailSource() {}

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        MailSources.registerFlowers(INSTANCE);
    }

    @Override
    public boolean hasUnheldMail(ServerPlayer player) {
        return !FlowerTributePool.waiting(player.getUUID()).isEmpty();
    }

    @Override
    public List<MailLetter> unheldMailFor(ServerPlayer player) {
        return FlowerTributePool.waiting(player.getUUID()).stream()
            .map(b -> new MailLetter(PREFIX + b.id(), "Flowers for " + b.name(), "", b.ts()))
            .toList();
    }

    @Override
    public ItemStack toBook(MailLetter letter, ServerPlayer player) {
        OptionalInt id = bookId(letter.letterId());
        if (id.isEmpty()) return ItemStack.EMPTY;
        return FlowerTributePool.waiting(player.getUUID()).stream()
            .filter(b -> b.id() == id.getAsInt()).findFirst()
            .map(b -> FlowerTributeBook.build(b, WorldInfoReporter.clientLanguage(player), player.registryAccess()))
            .orElse(ItemStack.EMPTY);
    }

    @Override
    public void markHeld(ServerPlayer player, String letterId) {
        bookId(letterId).ifPresent(id -> FlowerTributePool.taken(player.getUUID(), id));
    }

    /** The book id of one of this source's letters; empty for anyone else's. */
    static OptionalInt bookId(String letterId) {
        if (letterId == null || !letterId.startsWith(PREFIX)) return OptionalInt.empty();
        try {
            int id = Integer.parseInt(letterId.substring(PREFIX.length()));
            return id > 0 ? OptionalInt.of(id) : OptionalInt.empty();
        } catch (NumberFormatException e) {
            return OptionalInt.empty();
        }
    }
}
