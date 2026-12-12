package games.brennan.dungeontrain.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import games.brennan.dungeontrain.hack.HackReportReply;
import games.brennan.dungeontrain.hack.HackReports;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.HackReportOpenPacket;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * {@code /reporthack}: opens the hack report form ({@code client.hack.HackReportFlowScreen}, via
 * {@link HackReportOpenPacket}): what kind of hack, how a hacked item was found, and a comment.
 * {@code /reporthack <what happened>} skips the form and files the text at once, with the held item.
 *
 * <p>Everyone, any game mode; hidden from autocomplete ({@code cheat.HiddenCommands}) and allowed by
 * {@code cheat.CommandAllowlist}, so it never taints. The kind-of-hack question keeps its old id and labels,
 * translated under {@code discordpresence.survey.q.hack_report.*}.</p>
 */
public final class ReportHackCommand {

    public static final String HACK_REPORT_ID = "dungeontrain:hack_report";
    public static final String PROMPT = "What hack did you find?";
    /** The options, in the order {@link #CATEGORIES} maps them. */
    public static final List<String> OPTIONS = List.of("Hacked item", "Duplication", "A player cheating", "Other");
    /** Each option's report category (see {@code hack.HackReports#CATEGORIES}). */
    public static final List<String> CATEGORIES = List.of("item", "dupe", "player", "other");

    private ReportHackCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("reporthack")
            .requires(source -> true)
            .executes(ReportHackCommand::run)
            .then(Commands.argument("what", StringArgumentType.greedyString())
                .executes(ctx -> runText(ctx, StringArgumentType.getString(ctx, "what")))));
    }

    /** The category for the chosen option index; "other" for anything out of range. Pure. */
    public static String category(int index) {
        return index >= 0 && index < CATEGORIES.size() ? CATEGORIES.get(index) : "other";
    }

    /** {@code /reporthack <what happened>}: file it straight away, with the held item. */
    private static int runText(CommandContext<CommandSourceStack> ctx, String what) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!HackReports.report(player, "other", what, "command", player.getMainHandItem())) {
            HackReportReply.sendBusy(player);
            return 0;
        }
        HackReportReply.send(player);
        return 1;
    }

    private static int run(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        DungeonTrainNet.sendTo(player, new HackReportOpenPacket());
        return 1;
    }
}
