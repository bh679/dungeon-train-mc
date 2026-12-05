package games.brennan.dungeontrain.duel;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.event.DeathNoteGate;
import games.brennan.dungeontrain.narrative.BookFactory;
import games.brennan.dungeontrain.narrative.DeathNoteBookTag;
import games.brennan.dungeontrain.narrative.DeathNoteTitle;
import games.brennan.dungeontrain.narrative.NoteKind;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.train.TrainCarriageAppender;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import org.slf4j.Logger;

import java.util.List;
import java.util.UUID;

/**
 * Sign-time handling for a Duel Note (from the sign-book mixin). Unlike a Death or Love Note it acts
 * now: the relay is asked for the named player's next echo ahead of the author, and the answer
 * decides what happens to the book.
 * <ul>
 *   <li><b>An echo answers</b> — the note soul-burns and the duel is armed ({@link PendingDuels}); the
 *       echo waits at its own carriage ({@link DuelArrival}).</li>
 *   <li><b>No echo ahead</b> — the note burns for nothing.</li>
 *   <li><b>No answer at all</b> (no network consent, Kid mode, not on a train, the relay unreachable)
 *       — the book and quill come back, untouched. A failure never costs the player their note.</li>
 * </ul>
 * The signing inject must decide synchronously, so the book leaves the hand at once and is either
 * burned or handed back when the answer arrives on the server thread.
 */
public final class DuelNoteSigning {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String CHAT = "chat.dungeontrain.duelnote.";

    private DuelNoteSigning() {}

    public static void handleSigning(ServerPlayer player, String title, String author, List<String> pages,
                                     ItemStack writable) {
        String targetName = DeathNoteTitle.firstLineTarget(pages);

        ItemStack refund = writable.copyWithCount(1);
        writable.shrink(1);

        if (DuelLifeLimit.used(player)) {
            // One duel per life: this life has called its echo already.
            burn(player, title, author, pages);
            say(player, "limit");
            return;
        }
        if (targetName == null || targetName.isBlank()) {
            burn(player, title, author, pages);
            say(player, "no_name");
            return;
        }
        Integer carriage = TrainCarriageAppender.lastCarriageIndex(player.getUUID());
        if (carriage == null) {
            giveBack(player, refund);
            say(player, "no_train");
            return;
        }
        if (!DeathNoteGate.canSync(player)) {
            giveBack(player, refund);
            say(player, "unanswered");
            return;
        }

        say(player, "waiting", targetName);
        UUID authorId = player.getUUID();
        MinecraftServer server = player.getServer();
        int fromCarriage = carriage;
        DuelRelay.start(authorId, author, targetName, fromCarriage, RunIntegrity.isOffRecord(player),
                games.brennan.dungeontrain.narrative.NoteSpokenLines.fromPages(pages))
            .thenAccept(result -> server.execute(() ->
                finish(server, authorId, title, author, pages, refund, targetName, fromCarriage, result)));
    }

    /** Back on the server thread with the relay's answer. The author may have logged out meanwhile. */
    private static void finish(MinecraftServer server, UUID authorId, String title, String author,
                               List<String> pages, ItemStack refund, String targetName, int fromCarriage,
                               DuelRelay.StartResult result) {
        ServerPlayer player = server.getPlayerList().getPlayer(authorId);
        switch (result.status()) {
            case FOUND -> {
                DuelRelay.Echo echo = result.echo();
                PendingDuels pending = PendingDuels.get(server.overworld());
                boolean dev = title == null;               // a dev start has no book, and no limit
                if (!dev && DuelLifeLimit.used(player)) {
                    // A second note signed before the first one's answer landed: one duel per life.
                    burn(player, title, author, pages);
                    say(player, "limit");
                    return;
                }
                if (pending.hasEcho(authorId, echo.ownerId(), echo.carriage())) {
                    // Already called this life: the note burns, but one echo answers one duel.
                    if (player != null) {
                        burn(player, title, author, pages);
                        say(player, "already", echo.name().isBlank() ? targetName : echo.name());
                    }
                    return;
                }
                pending.add(new PendingDuels.PendingDuel(authorId,
                    result.duelId(), echo.ownerId(), echo.name().isBlank() ? targetName : echo.name(),
                    echo.carriage(), echo.skinUrl(), echo.snapshot()));
                if (!dev) DuelLifeLimit.markUsed(player);
                LOGGER.info("[DungeonTrain] Duel {}: {} called the echo of {} (carriage {}, from {}).",
                    result.duelId(), author, echo.name(), echo.carriage(), fromCarriage);
                if (player != null) {
                    burn(player, title, author, pages);
                    say(player, "taken", echo.name().isBlank() ? targetName : echo.name());
                }
            }
            case NONE -> {
                if (player != null) {
                    burn(player, title, author, pages);
                    say(player, "no_echo", targetName);
                }
            }
            default -> {
                if (player != null) {
                    giveBack(player, refund);
                    say(player, "unanswered");
                } else {
                    LOGGER.info("[DungeonTrain] Duel start for {} got no answer after they left; book not returned.", author);
                }
            }
        }
    }

    /**
     * Dev only ({@code /dtechotest duel <name>}): ask the relay for {@code targetName}'s next echo from
     * here and arm the duel exactly as a signed note would, with no book involved.
     */
    public static void startForDev(ServerPlayer player, String targetName) {
        Integer carriage = TrainCarriageAppender.lastCarriageIndex(player.getUUID());
        if (carriage == null) {
            say(player, "no_train");
            return;
        }
        say(player, "waiting", targetName);
        UUID authorId = player.getUUID();
        MinecraftServer server = player.getServer();
        int fromCarriage = carriage;
        DuelRelay.start(authorId, player.getGameProfile().getName(), targetName, fromCarriage,
                RunIntegrity.isOffRecord(player), List.of())
            .thenAccept(result -> server.execute(() ->
                finish(server, authorId, null, player.getGameProfile().getName(), List.of(), null,
                    targetName, fromCarriage, result)));
    }

    /** Drop the signed note, tagged to soul-burn like a Death Note, in the Duel Note's own colour. */
    private static void burn(ServerPlayer player, String title, String author, List<String> pages) {
        if (title == null) return;                       // a dev start has no book
        // Earned only when the note is spent: a note handed back unused has not been signed away.
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, "submitted_duel_note");
        ItemStack book = BookFactory.buildPlainBook(title, author, pages);
        DeathNoteBookTag.stamp(book);
        book.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(NoteKind.DUEL.modelData()));
        player.drop(book, false, false);
        player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).incrementBooksWritten();
        games.brennan.dungeontrain.narrative.reply.ReplyUnlock.onBookWritten(player);
    }

    private static void giveBack(ServerPlayer player, ItemStack refund) {
        if (refund == null) return;                      // a dev start has no book
        if (!player.getInventory().add(refund)) player.drop(refund, false, false);
    }

    private static void say(ServerPlayer player, String key, Object... args) {
        Object[] styled = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            styled[i] = Component.literal(String.valueOf(args[i])).withStyle(ChatFormatting.RED);
        }
        player.sendSystemMessage(Component.translatable(CHAT + key, styled).withStyle(ChatFormatting.DARK_GRAY));
    }
}
