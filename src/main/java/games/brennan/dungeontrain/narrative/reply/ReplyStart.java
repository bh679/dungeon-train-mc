package games.brennan.dungeontrain.narrative.reply;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.narrative.BookCopy;
import games.brennan.dungeontrain.narrative.SharedBookReadTag;
import games.brennan.dungeontrain.net.OpenReplyEditorPacket;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.component.WrittenBookContent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The server half of the Reply button.
 *
 * <ol>
 *   <li>{@link #begin}: the client asks before it closes the book, so the held book can be checked
 *       (same pool id, not a copy) and what it is a reply to is read off it.</li>
 *   <li>The client then closes the book, which may burn it ({@code StartingBookClosedPacket}).</li>
 *   <li>A couple of ticks later, after that close, {@link #onServerTick} moves a Book and Quill into
 *       the hand, stamps it as a reply draft and tells the client to open the editor on it.</li>
 * </ol>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ReplyStart {

    /** Ticks to wait so the close (and its burn) has run before the hand-off. */
    static final int HANDOFF_DELAY_TICKS = 2;
    /** A request older than this is dropped (player left, packet lost). */
    static final int EXPIRE_TICKS = 100;
    static final int MAX_PAGE_CHARS = 1024;

    private record Pending(ReplyTag.Draft draft, int createdTick) {}

    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();

    private ReplyStart() {}

    public static void begin(ServerPlayer player, int sharedId, int priorReplies) {
        if (player == null || sharedId <= 0) return;
        if (!ReplyUnlock.isUnlocked(player)) return; // no book written yet, in any life: no Reply
        ItemStack held = matching(player.getMainHandItem(), sharedId);
        if (held == null) held = matching(player.getOffhandItem(), sharedId);
        if (held == null) return; // no longer holding that book: nothing to reply to
        if (findWritable(player.getInventory()) < 0) return;

        WrittenBookContent content = held.get(DataComponents.WRITTEN_BOOK_CONTENT);
        String title = content == null ? "" : content.title().raw();
        String author = content == null ? "" : content.author();
        Optional<ReplyTag.Source> source = ReplyTag.readSource(held);
        int rootId = source.map(ReplyTag.Source::rootId).orElse(sharedId);
        String rootTitle = source.map(ReplyTag.Source::rootTitle).orElse(title);
        ReplyTag.Draft draft = new ReplyTag.Draft(sharedId, rootId, rootTitle, author, priorReplies + 1);
        PENDING.put(player.getUUID(), new Pending(draft, player.getServer().getTickCount()));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) return;
        int now = event.getServer().getTickCount();
        PENDING.entrySet().removeIf(e -> {
            Pending p = e.getValue();
            if (now - p.createdTick() > EXPIRE_TICKS) return true;
            if (now - p.createdTick() < HANDOFF_DELAY_TICKS) return false;
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(e.getKey());
            if (player != null) handOff(player, p.draft());
            return true;
        });
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.getEntity().getUUID());
    }

    private static void handOff(ServerPlayer player, ReplyTag.Draft draft) {
        Inventory inv = player.getInventory();
        int slot = findWritable(inv);
        if (slot < 0) return;
        InteractionHand hand;
        if (slot == Inventory.SLOT_OFFHAND) {
            hand = InteractionHand.OFF_HAND;
        } else {
            hand = InteractionHand.MAIN_HAND;
            if (slot != inv.selected) {
                ItemStack moving = inv.getItem(slot);
                inv.setItem(slot, inv.getItem(inv.selected));
                inv.setItem(inv.selected, moving);
            }
        }
        ItemStack book = player.getItemInHand(hand);
        if (book.getCount() > 1) {
            // Blank Book and Quills can stack (Archivist perk): only ONE becomes the reply draft, or
            // every book in the stack would sign as a reply.
            ItemStack rest = book.copyWithCount(book.getCount() - 1);
            book.setCount(1);
            if (!inv.add(rest)) player.drop(rest, false);
        }
        ReplyTag.stampDraft(book, draft);
        // Visible while it is a reply draft, so a Book and Quill closed mid-reply is never a surprise
        // Re:"…" later. The sign hook takes the name off the written copy.
        book.set(DataComponents.CUSTOM_NAME, ReplyTag.draftName(draft));
        inv.setChanged();
        player.containerMenu.broadcastChanges();

        List<String> pages = prefill(pagesOf(book), draft.author());
        PacketDistributor.sendToPlayer(player,
                new OpenReplyEditorPacket(hand.ordinal(), pages, draft.title(), draft.rootId()));
    }

    /** Line 1 addresses the original author; the writer starts on line 2. Pure. */
    static List<String> prefill(List<String> pages, String author) {
        List<String> out = new ArrayList<>(pages);
        if (author == null || author.isBlank()) return out.isEmpty() ? List.of("") : out;
        String line = author.strip() + ",\n";
        if (out.isEmpty() || out.get(0).isBlank()) {
            if (out.isEmpty()) out.add(line);
            else out.set(0, line);
        } else if (!out.get(0).startsWith(line)) {
            String first = line + out.get(0);
            if (first.length() <= MAX_PAGE_CHARS) out.set(0, first);
            else out.add(0, line);
        }
        return out;
    }

    /** Slot of the Book and Quill to use: the first blank one, else the first one; -1 when none. */
    static int findWritable(Inventory inv) {
        int first = -1;
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack s = inv.items.get(i);
            if (!s.is(Items.WRITABLE_BOOK)) continue;
            if (isBlank(s)) return i;
            if (first < 0) first = i;
        }
        ItemStack off = inv.getItem(Inventory.SLOT_OFFHAND);
        boolean offWritable = off.is(Items.WRITABLE_BOOK);
        if (offWritable && isBlank(off)) return Inventory.SLOT_OFFHAND;
        if (first >= 0) return first;
        return offWritable ? Inventory.SLOT_OFFHAND : -1;
    }

    private static boolean isBlank(ItemStack s) {
        for (String p : pagesOf(s)) {
            if (!p.isBlank()) return false;
        }
        return true;
    }

    private static List<String> pagesOf(ItemStack s) {
        WritableBookContent c = s.get(DataComponents.WRITABLE_BOOK_CONTENT);
        if (c == null) return List.of();
        return c.pages().stream().map(Filterable::raw).toList();
    }

    private static ItemStack matching(ItemStack held, int sharedId) {
        if (held == null || held.isEmpty() || BookCopy.isCopy(held)) return null;
        var id = SharedBookReadTag.readId(held);
        return id.isPresent() && id.getAsInt() == sharedId ? held : null;
    }
}
