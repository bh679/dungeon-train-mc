package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.menu.ItemIconButton;
import games.brennan.dungeontrain.mixin.client.BookViewScreenAccessor;
import games.brennan.dungeontrain.narrative.BookCopy;
import games.brennan.dungeontrain.narrative.SharedBookReadTag;
import games.brennan.dungeontrain.narrative.reply.ReplyTag;
import games.brennan.dungeontrain.net.BookReplyStartPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.client.gui.screens.inventory.LecternScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The Reply button: a Book and Quill icon beside Done on the last page of a community (player-written)
 * book. Hover says "Reply". Greyed out while the player carries no Book and Quill.
 *
 * <p>Pressing it asks the server to hand over a Book and Quill for the reply
 * ({@link BookReplyStartPacket}, sent while the book is still held so the server can check it), then
 * closes the book. The server opens the editor once it is in the hand ({@link BookReplyEditorClient}).</p>
 *
 * <p>Held books only: never a lectern, never a copy, never a book without a relay pool id. Only for a
 * player who has written a book of their own in some life ({@link ReplyUnlockClient}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class BookReplyButton {

    static final String KEY = "gui.dungeontrain.book.reply";
    private static final int SIZE = 20;
    private static final int GAP = 4;

    private static @Nullable ReplyIconButton button;
    private static @Nullable BookViewScreen screen;
    private static @Nullable ItemStack book;

    private BookReplyButton() {}

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof BookViewScreen view) || view instanceof LecternScreen) return;
        if (!ReplyUnlockClient.isUnlocked()) {
            clear(); // never written a book, in any life: no Reply button at all
            return;
        }
        ItemStack held = heldSharedBook();
        if (held == null) {
            clear();
            return;
        }
        screen = view;
        book = held;
        ReplyIconButton b = new ReplyIconButton(btn -> reply());
        b.setTooltip(Tooltip.create(Component.translatable(KEY)));
        button = b;
        event.addListener(b);
        update(view, b);
    }

    @SubscribeEvent
    public static void onScreenRenderPre(ScreenEvent.Render.Pre event) {
        ReplyIconButton b = button;
        if (b != null && event.getScreen() == screen) update(screen, b);
    }

    @SubscribeEvent
    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (event.getScreen() == screen) clear();
    }

    private static void clear() {
        screen = null;
        button = null;
        book = null;
    }

    private static void update(BookViewScreen view, ReplyIconButton b) {
        b.visible = onLastPage(view);
        b.active = carriesBookAndQuill();
        Button done = doneButton(view);
        if (done != null) {
            b.setPosition(done.getRight() + GAP, done.getY());
        } else {
            b.setPosition(view.width / 2 + 100 + GAP, 196);
        }
    }

    private static boolean onLastPage(BookViewScreen view) {
        BookViewScreenAccessor acc = (BookViewScreenAccessor) (Object) view;
        BookViewScreen.BookAccess access = acc.dungeontrain$getBookAccess();
        if (access == null || access.getPageCount() <= 0) return false;
        return acc.dungeontrain$getCurrentPage() >= access.getPageCount() - 1;
    }

    private static @Nullable Button doneButton(BookViewScreen view) {
        String done = CommonComponents.GUI_DONE.getString();
        for (GuiEventListener child : view.children()) {
            if (child instanceof Button other && other != button && done.equals(other.getMessage().getString())) {
                return other;
            }
        }
        return null;
    }

    /** The held community book (main hand first), or null when neither hand holds one. */
    private static @Nullable ItemStack heldSharedBook() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return null;
        for (ItemStack s : List.of(player.getMainHandItem(), player.getOffhandItem())) {
            if (!s.is(Items.WRITTEN_BOOK) || BookCopy.isCopy(s)) continue;
            if (SharedBookReadTag.readId(s).isPresent()) return s;
        }
        return null;
    }

    private static boolean carriesBookAndQuill() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return false;
        Inventory inv = player.getInventory();
        for (ItemStack s : inv.items) {
            if (s.is(Items.WRITABLE_BOOK)) return true;
        }
        return inv.getItem(Inventory.SLOT_OFFHAND).is(Items.WRITABLE_BOOK);
    }

    private static void reply() {
        ItemStack held = book;
        if (held == null || !carriesBookAndQuill()) return;
        var id = SharedBookReadTag.readId(held);
        if (id.isEmpty()) return;
        int rootId = ReplyTag.readSource(held).map(ReplyTag.Source::rootId).orElse(id.getAsInt());
        // Ask first, while the book is still in hand; closing may burn it.
        DungeonTrainNet.sendToServer(new BookReplyStartPacket(id.getAsInt(), BookReplyStore.repliesTo(rootId)));
        Minecraft.getInstance().setScreen(null);
    }

    /** {@link ItemIconButton} whose icon also greys out when the button is inactive. */
    static final class ReplyIconButton extends ItemIconButton {
        ReplyIconButton(OnPress onPress) {
            super(0, 0, SIZE, new ItemStack(Items.WRITABLE_BOOK), Component.translatable(KEY), onPress);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            super.renderWidget(g, mouseX, mouseY, partialTick);
            if (this.active) return;
            g.pose().pushPose();
            g.pose().translate(0, 0, 250);
            g.fill(getX() + 2, getY() + 2, getRight() - 2, getBottom() - 2, 0xA0404040);
            g.pose().popPose();
        }
    }
}
