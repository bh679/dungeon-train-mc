package games.brennan.dungeontrain.mail;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.narrative.reply.ReplyMail;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

import java.util.List;

/**
 * The mailbox's real mail: replies to books the player wrote, from the book Reply feature
 * ({@link ReplyMail}). A pass-through: {@code ReplyMail} keeps its own letter record, so neither side
 * depends on the other's types. Registered at every server start, so a dev stub installed in one world
 * ({@code /dungeontrain debug mailbox mail add}) never carries into the next.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ReplyMailSource implements MailSource {

    public static final ReplyMailSource INSTANCE = new ReplyMailSource();

    private ReplyMailSource() {}

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        MailSources.register(INSTANCE);
    }

    @Override
    public boolean hasUnheldMail(ServerPlayer player) {
        return ReplyMail.hasUnheldMail(player);
    }

    @Override
    public List<MailLetter> unheldMailFor(ServerPlayer player) {
        return ReplyMail.unheldMailFor(player).stream()
            .map(l -> new MailLetter(l.letterId(), l.title(), l.author(), l.createdAt()))
            .toList();
    }

    @Override
    public ItemStack toBook(MailLetter letter, ServerPlayer player) {
        return ReplyMail.toBook(
            new ReplyMail.MailLetter(letter.letterId(), letter.title(), letter.author(), letter.createdAt()), player);
    }

    @Override
    public void markHeld(ServerPlayer player, String letterId) {
        ReplyMail.markHeld(player, letterId);
    }

    @Override
    public void markInTransit(ServerPlayer player, String letterId) {
        ReplyMail.markInTransit(player, letterId);
    }
}
