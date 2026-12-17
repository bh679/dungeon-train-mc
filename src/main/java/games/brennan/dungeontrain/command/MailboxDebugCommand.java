package games.brennan.dungeontrain.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.mail.DevStubMailSource;
import games.brennan.dungeontrain.mail.MailSources;
import games.brennan.dungeontrain.mail.MailboxDelivery;
import games.brennan.dungeontrain.mail.NoteStoryMailSource;
import games.brennan.dungeontrain.narrative.CursedStoryPool;
import games.brennan.dungeontrain.narrative.NoteKind;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /dungeontrain debug mailbox …}: test the mailbox without the book Reply feature.
 * <ul>
 *   <li>{@code mail add <n>}: queue n made-up letters for you (dev builds: installs the stub source).</li>
 *   <li>{@code mail clear}: drop them.</li>
 *   <li>{@code mail flowers <n>}: queue a made-up book of n flowers (dev builds; leaves no trace).</li>
 *   <li>{@code mail note [death|love] [outcome]}: queue a made-up story of one of your notes (dev builds;
 *       reading it leaves no trace, locally or on the relay).</li>
 *   <li>{@code place}: deliver your mailbox now (needs mail and a carriage).</li>
 *   <li>{@code clear}: take your mailbox away.</li>
 *   <li>{@code status}: the source, your unheld count, login gate / held / in transit, and your mailbox spot.</li>
 *   <li>{@code mine [owner]}: break your mailbox (or try to break {@code owner}'s) as mining it would.</li>
 * </ul>
 */
final class MailboxDebugCommand {

    private MailboxDebugCommand() {}

    static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("mailbox")
            .then(Commands.literal("mail")
                .then(Commands.literal("add")
                    .then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
                        .executes(ctx -> addMail(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count")))))
                .then(Commands.literal("clear").executes(ctx -> clearMail(ctx.getSource())))
                .then(Commands.literal("flowers")
                    .then(Commands.argument("count", IntegerArgumentType.integer(1, 200))
                        .executes(ctx -> addFlowers(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count")))))
                .then(Commands.literal("note")
                    .executes(ctx -> addNote(ctx.getSource(), "death", ""))
                    .then(Commands.argument("kind", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                            java.util.List.of("death", "love"), b))
                        .executes(ctx -> addNote(ctx.getSource(),
                            com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "kind"), ""))
                        .then(Commands.argument("outcome", com.mojang.brigadier.arguments.StringArgumentType.word())
                            .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                java.util.List.of("none", "echo_killed_target", "target_killed_echo"), b))
                            .executes(ctx -> addNote(ctx.getSource(),
                                com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "kind"),
                                com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "outcome")))))))
            .then(Commands.literal("place").executes(ctx -> place(ctx.getSource())))
            .then(Commands.literal("clear").executes(ctx -> clear(ctx.getSource())))
            .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
            .then(Commands.literal("goto")
                .executes(ctx -> goTo(ctx.getSource(), 1.5))
                .then(Commands.argument("distance", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.5, 8))
                    .executes(ctx -> goTo(ctx.getSource(),
                        com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "distance")))))
            .then(Commands.literal("press")
                .executes(ctx -> press(ctx.getSource()))
            )
            .then(Commands.literal("mine").executes(ctx -> mine(ctx.getSource()))
                .then(Commands.argument("owner", net.minecraft.commands.arguments.EntityArgument.player())
                    .executes(ctx -> mineOf(ctx.getSource(),
                        net.minecraft.commands.arguments.EntityArgument.getPlayer(ctx, "owner")))));
    }

    /** Try to break another player's mailbox through your own game mode (a non-owner is refused). */
    private static int mineOf(CommandSourceStack source, ServerPlayer owner) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        boolean broke = MailboxDelivery.mineAs(player, owner);
        source.sendSuccess(() -> Component.literal(broke ? "Mailbox mined." : "Mailbox not mined."), false);
        return broke ? 1 : 0;
    }

    /** Break your mailbox as finishing mining it would (your game mode, your held tool). */
    private static int mine(CommandSourceStack source) throws CommandSyntaxException {
        boolean ok = MailboxDelivery.mineAsPlayer(source.getPlayerOrException());
        if (ok) source.sendSuccess(() -> Component.literal("Mailbox mined."), false);
        else source.sendFailure(Component.literal("You have no mailbox loaded."));
        return ok ? 1 : 0;
    }

    /** Stand {@code distance} blocks out from your mailbox's face, looking at it. */
    private static int goTo(CommandSourceStack source, double distance) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        boolean ok = MailboxDelivery.standBefore(player, distance);
        if (!ok) source.sendFailure(Component.literal("You have no mailbox loaded."));
        return ok ? 1 : 0;
    }

    /** Press your mailbox's button, the same call a right-click makes. */
    private static int press(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        boolean ok = MailboxDelivery.pressAsOwner(player);
        if (!ok) source.sendFailure(Component.literal("You have no mailbox loaded."));
        return ok ? 1 : 0;
    }

    private static int addMail(CommandSourceStack source, int count) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!DungeonTrain.isDevBuild()) {
            source.sendFailure(Component.literal("Test mail is for dev builds only."));
            return 0;
        }
        if (MailSources.current().orElse(null) != DevStubMailSource.INSTANCE) MailSources.register(DevStubMailSource.INSTANCE);
        DevStubMailSource.INSTANCE.add(player.getUUID(), count);
        int now = DevStubMailSource.INSTANCE.count(player.getUUID());
        source.sendSuccess(() -> Component.literal("Queued " + count + " test letters (" + now + " waiting)."), false);
        return now;
    }

    private static int addNote(CommandSourceStack source, String kind, String outcome) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!DungeonTrain.isDevBuild()) {
            source.sendFailure(Component.literal("Test mail is for dev builds only."));
            return 0;
        }
        NoteKind k = "love".equalsIgnoreCase(kind) ? NoteKind.LOVE : NoteKind.DEATH;
        String end = "none".equalsIgnoreCase(outcome) ? "" : outcome;
        CursedStoryPool.Story s = CursedStoryPool.addDevStub(player.getUUID(), "Mail Tester", k, end);
        int now = NoteStoryMailSource.pending(player);
        source.sendSuccess(() -> Component.literal("Queued test " + k.id() + " note story " + s.id()
            + (end.isEmpty() ? "" : " (" + end + ")") + " (" + now + " stories waiting)."), false);
        return now;
    }

    private static int addFlowers(CommandSourceStack source, int flowers) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!DungeonTrain.isDevBuild()) {
            source.sendFailure(Component.literal("Test mail is for dev builds only."));
            return 0;
        }
        int now = games.brennan.dungeontrain.narrative.FlowerTributePool.addDevStub(player, flowers);
        source.sendSuccess(() -> Component.literal("Queued a book of " + flowers + " flowers (" + now + " books waiting)."), false);
        return now;
    }

    private static int clearMail(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        DevStubMailSource.INSTANCE.clear(player.getUUID());
        source.sendSuccess(() -> Component.literal("Test letters cleared."), false);
        return 1;
    }

    private static int place(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        MailboxDelivery.remove(player);
        boolean ok = MailboxDelivery.deliver(player, true);
        if (ok) source.sendSuccess(() -> Component.literal("Mailbox delivered."), false);
        else source.sendFailure(Component.literal("No mailbox: not on a carriage, or no room nearby."));
        return ok ? 1 : 0;
    }

    private static int clear(CommandSourceStack source) throws CommandSyntaxException {
        MailboxDelivery.remove(source.getPlayerOrException());
        source.sendSuccess(() -> Component.literal("Mailbox removed."), false);
        return 1;
    }

    private static int status(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        String src = MailSources.current().map(s -> s.getClass().getSimpleName()).orElse("none");
        boolean has = MailSources.hasUnheldMail(player);
        String spot = MailboxDelivery.describe(player);
        String reply = games.brennan.dungeontrain.narrative.reply.ReplyMail.describe(player);
        int stories = NoteStoryMailSource.pending(player);
        int flowers = games.brennan.dungeontrain.narrative.FlowerTributePool.waiting(player.getUUID()).size();
        source.sendSuccess(() -> Component.literal("Mail source: " + src + ", note stories waiting: " + stories
            + ", flower books waiting: " + flowers
            + ", unheld mail: " + has + " (" + reply + "), mailbox: " + spot), false);
        return has ? 1 : 0;
    }
}
