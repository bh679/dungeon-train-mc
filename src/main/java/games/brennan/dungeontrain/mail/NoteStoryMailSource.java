package games.brennan.dungeontrain.mail;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.narrative.CursedBookFactory;
import games.brennan.dungeontrain.narrative.CursedStoryPool;
import games.brennan.dungeontrain.narrative.PlayerPlayedMarker;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * The stories of the player's own Death Notes and Love Notes that have landed in someone else's world
 * ({@link CursedStoryPool}), as mail. Each untold story is one letter, id {@code note-<id>}; its book is
 * rolled by {@link CursedBookFactory} when it is taken out.
 *
 * <p>A story handed over (held or shot out) is marked delivered for this life; reading the book retires it
 * for good ({@code StartingBookEvents.handleStartingBookClosed}). An unread one comes back next life. A
 * story no book can be written for (its pool unauthored) is also marked delivered, so it never jams the
 * mailbox.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class NoteStoryMailSource implements MailSource {

    public static final NoteStoryMailSource INSTANCE = new NoteStoryMailSource();

    static final String PREFIX = "note-";

    private NoteStoryMailSource() {}

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        MailSources.registerNotes(INSTANCE);
    }

    @Override
    public boolean hasUnheldMail(ServerPlayer player) {
        return CursedStoryPool.hasPending(player.getUUID());
    }

    @Override
    public List<MailLetter> unheldMailFor(ServerPlayer player) {
        List<MailLetter> out = new ArrayList<>();
        for (CursedStoryPool.Story s : CursedStoryPool.untold(player.getUUID())) {
            long at = s.landedTs() > 0 ? s.landedTs() : s.signedTs();
            out.add(new MailLetter(letterId(s.id()), s.kind().englishTitle(), "", at));
        }
        return out;
    }

    @Override
    public ItemStack toBook(MailLetter letter, ServerPlayer player) {
        OptionalInt id = storyId(letter.letterId());
        if (id.isEmpty()) return ItemStack.EMPTY;
        UUID uuid = player.getUUID();
        Optional<CursedStoryPool.Story> story = CursedStoryPool.untold(uuid).stream()
            .filter(s -> s.id() == id.getAsInt()).findFirst();
        if (story.isEmpty()) return ItemStack.EMPTY;
        long seed = player.serverLevel().getGameTime()
            ^ uuid.getLeastSignificantBits()
            ^ (uuid.getMostSignificantBits() << 1);
        Optional<ItemStack> book = CursedBookFactory.roll(seed, story.get(),
            PlayerPlayedMarker.seenDimensionVariants(uuid),
            key -> PlayerPlayedMarker.markDimensionVariantSeen(uuid, key));
        if (book.isEmpty()) {
            // No prose authored for it: skip it this life, as the old welcome strike did.
            CursedStoryPool.markDelivered(uuid, id.getAsInt());
            return ItemStack.EMPTY;
        }
        return book.get();
    }

    @Override
    public void markHeld(ServerPlayer player, String letterId) {
        storyId(letterId).ifPresent(id -> CursedStoryPool.markDelivered(player.getUUID(), id));
    }

    @Override
    public void markInTransit(ServerPlayer player, String letterId) {
        markHeld(player, letterId); // shot out for its owner alone; if it is lost, it comes back next life
    }

    /** For {@code /dungeontrain debug mailbox status}. */
    public static int pending(ServerPlayer player) {
        return CursedStoryPool.untold(player.getUUID()).size();
    }

    static String letterId(int storyId) {
        return PREFIX + storyId;
    }

    /** The story id of one of this source's letters; empty for anyone else's. */
    static OptionalInt storyId(String letterId) {
        if (letterId == null || !letterId.startsWith(PREFIX)) return OptionalInt.empty();
        try {
            int id = Integer.parseInt(letterId.substring(PREFIX.length()));
            return id > 0 ? OptionalInt.of(id) : OptionalInt.empty();
        } catch (NumberFormatException e) {
            return OptionalInt.empty();
        }
    }
}
