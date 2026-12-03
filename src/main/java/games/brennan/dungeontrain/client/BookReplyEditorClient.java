package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.mixin.client.BookEditScreenAccessor;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.MailHeldSyncPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WritableBookContent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Opens the Book and Quill for a reply (sent by the server once it is in the hand): line 1 already
 * addresses the original's author, the cursor waits on line 2, and the sign page has the reply's
 * {@code Re:"…"} title ready, so Sign works without typing one. The server sets the final title.
 *
 * <p>Built from the packet's pages, like {@link LetterEditorClient}; vanilla signs whatever real stack
 * is in that hand slot. Also syncs this machine's held reply letters to the server on login.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class BookReplyEditorClient {

    private static BookEditScreen open;
    private static int openRootId;

    private BookReplyEditorClient() {}

    public static void open(int handOrdinal, List<String> pages, String title, int rootId) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;
        InteractionHand[] hands = InteractionHand.values();
        InteractionHand hand = handOrdinal >= 0 && handOrdinal < hands.length ? hands[handOrdinal] : InteractionHand.MAIN_HAND;

        ItemStack book = new ItemStack(Items.WRITABLE_BOOK);
        List<Filterable<String>> content = new ArrayList<>();
        for (String p : pages) content.add(Filterable.passThrough(p));
        book.set(DataComponents.WRITABLE_BOOK_CONTENT, new WritableBookContent(content));

        BookEditScreen screen = new BookEditScreen(player, book, hand);
        mc.setScreen(screen);
        BookEditScreenAccessor acc = (BookEditScreenAccessor) (Object) screen;
        acc.dungeontrain$setTitle(title == null ? "" : title);
        // The prefilled name is a change vanilla must send, even if the player only signs.
        acc.dungeontrain$setModified(true);
        acc.dungeontrain$getPageEdit().setCursorToEnd();
        open = screen;
        openRootId = rootId;
    }

    /** From the sign hook: count the reply toward this chain's next number. */
    public static void onSigned(BookEditScreen screen) {
        if (screen != null && screen == open) BookReplyStore.recordReply(openRootId);
    }

    @SubscribeEvent
    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (event.getScreen() == open) open = null;
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        // Always sent, even empty: the server holds this player's mail back until it arrives.
        List<Integer> held;
        try {
            held = new ArrayList<>(BookReplyStore.heldMail());
        } catch (Throwable t) {
            held = new ArrayList<>(); // nothing held is the safe state; the mailbox may offer a letter again
        }
        try {
            DungeonTrainNet.sendToServer(new MailHeldSyncPacket(held));
        } catch (Throwable ignored) {
            // the server opens the gate by itself after a short wait
        }
    }
}
