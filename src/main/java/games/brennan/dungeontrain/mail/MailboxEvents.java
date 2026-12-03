package games.brennan.dungeontrain.mail;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.mail.MailboxBlock;
import games.brennan.dungeontrain.block.mail.MailboxBlockEntity;
import games.brennan.dungeontrain.narrative.SharedBookReadTag;
import games.brennan.dungeontrain.narrative.reply.ReplyMail;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.OptionalInt;

/**
 * The mailbox's two guards:
 * <ul>
 *   <li>Only its owner can break it. Anyone else is told whose it is and the break is cancelled (the block
 *       is sent back to their client), so nobody can tip someone else's letters out far from them.</li>
 *   <li>A letter becomes held when its owner actually has it: picking up a reply book that is their mail
 *       (one shot out of the mailbox, or found any other way) marks it held ({@link ReplyMail#noteObtained}).</li>
 * </ul>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MailboxEvents {

    private MailboxEvents() {}

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getState().getBlock() instanceof MailboxBlock)) return;
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        if (!(event.getLevel().getBlockEntity(event.getPos()) instanceof MailboxBlockEntity be)) return;
        if (be.owner() == null || be.isOwner(player)) return;
        event.setCanceled(true);
        player.displayClientMessage(Component.translatable("chat.dungeontrain.mailbox.not_yours", be.ownerName())
            .withStyle(ChatFormatting.GRAY), false);
    }

    @SubscribeEvent
    public static void onPickup(ItemEntityPickupEvent.Post event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        OptionalInt id = SharedBookReadTag.readId(event.getOriginalStack());
        if (id.isPresent()) ReplyMail.noteObtained(player, id.getAsInt());
    }
}
