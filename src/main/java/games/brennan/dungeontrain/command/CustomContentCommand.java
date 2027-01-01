package games.brennan.dungeontrain.command;

import com.mojang.brigadier.CommandDispatcher;
import games.brennan.dungeontrain.cheat.ActionReach;
import games.brennan.dungeontrain.cheat.EditorContentIntegrity;
import games.brennan.dungeontrain.cheat.LiveServer;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.event.CheatDetectionEvents;
import games.brennan.dungeontrain.event.CustomContentPromptEvents;
import games.brennan.dungeontrain.world.CustomContentChoice;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /customcontent <on|off|status>} — turn custom Train Editor content on
 * or off for this world, and report what is installed.
 *
 * <p>The chat notices link straight here, so a player who picked "Disable" (or ticked Remember and
 * later changed their mind) can switch without editing files. What loads can be switched back and
 * forth; Free Play can't. Turning the content on makes the world Free Play for good
 * ({@link EditorContentIntegrity#isWorldFreePlay}), so a Ranked run is asked first.</p>
 *
 * <p><b>A root command with {@code requires(s -> true)}, not a {@code /dt}
 * subcommand</b> — deliberately, and for the same reason {@code /fixaisconfig}
 * is one. The {@code /dungeontrain} root is gated at permission level 2, so in
 * an ordinary Survival world without cheats the whole tree is invisible and a
 * clicked link dead-ends in "Unknown or incomplete command". The player this
 * command exists for is precisely that player.</p>
 *
 * <p>{@code on} and {@code off} belong to the world's host (cheats or not), an operator, or the
 * console ({@link ActionReach}): the switch changes the train for everyone, and {@code on} makes the
 * whole world Free Play for good. A guest can only ask for the status.</p>
 *
 * <p><b>Must stay in {@code CommandAllowlist.ALLOWED_ROOTS}.</b> This is what the
 * "turn it off" link runs, and {@code on} asks its own Free Play question.</p>
 */
public final class CustomContentCommand {

    private CustomContentCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("customcontent")
            .requires(source -> true) // everyone, any game mode — see class doc
            .then(Commands.literal("status")
                .executes(ctx -> runStatus(ctx.getSource())))
            .then(Commands.literal("on")
                .requires(ActionReach::answersForWorld)
                .executes(ctx -> runOn(ctx.getSource())))
            .then(Commands.literal("off")
                .requires(ActionReach::answersForWorld)
                .executes(ctx -> runSet(ctx.getSource(), CustomContentChoice.DISABLE)))
            .executes(ctx -> runStatus(ctx.getSource())));
    }

    private static int runStatus(CommandSourceStack source) {
        if (!EditorContentIntegrity.hasCustomContent()) {
            source.sendSuccess(() -> Component.translatable("commands.dungeontrain.customcontent.none")
                .withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        String packages = String.join(", ", EditorContentIntegrity.contentPackageNames());
        boolean suppressed = EditorContentIntegrity.isSuppressed();
        // On but not Free Play = the dev waiver is in force (DEV_IGNORE on a dev build).
        boolean devIgnored = !suppressed && !EditorContentIntegrity.isSessionFreePlay();
        source.sendSuccess(() -> Component.translatable(
                suppressed
                    ? "commands.dungeontrain.customcontent.status.off"
                    : devIgnored
                        ? "commands.dungeontrain.customcontent.status.dev_ignored"
                        : "commands.dungeontrain.customcontent.status.on",
                packages)
            .withStyle(suppressed ? ChatFormatting.GRAY : ChatFormatting.AQUA), false);
        return 1;
    }

    /** Confirmed first by a player whose run still counts; a server console has nobody to ask. */
    private static int runOn(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (LiveServer.isEnforcing() && EditorContentIntegrity.hasCustomContent()) {
            if (player == null) {
                source.sendFailure(Component.translatable("commands.dungeontrain.server.refused", "/customcontent on"));
                return 0;
            }
            CheatDetectionEvents.askLive(player, "/customcontent on");
            return 1;
        }
        if (player == null || !EditorContentIntegrity.hasCustomContent()
                || EditorContentIntegrity.isWorldFreePlay() || RunIntegrity.isCheated(player)) {
            return runSet(source, CustomContentChoice.ALLOW);
        }
        CheatDetectionEvents.requestFreePlayConfirm(player, "/customcontent on",
            Component.translatable("chat.dungeontrain.free_play.cause.custom_content"),
            () -> runSet(source, CustomContentChoice.ALLOW));
        return 1;
    }

    private static int runSet(CommandSourceStack source, CustomContentChoice choice) {
        if (!EditorContentIntegrity.hasCustomContent()) {
            source.sendFailure(Component.translatable("commands.dungeontrain.customcontent.none"));
            return 0;
        }
        boolean flipped = EditorContentIntegrity.setWorldChoice(source.getServer(), choice);
        // Settle Free Play before reporting: turning the content on is what makes the world Free Play,
        // for everyone on it. See CustomContentPromptEvents.
        CustomContentPromptEvents.onChoiceApplied(source.getServer());
        boolean suppressed = choice.suppressesContent();
        if (!flipped) {
            // The choice is recorded either way (UNSET -> DISABLE records an answer without changing
            // what loads), but nothing needs re-stamping, so say so rather than implying a reload.
            source.sendSuccess(() -> Component.translatable(
                    suppressed
                        ? "commands.dungeontrain.customcontent.already_off"
                        : "commands.dungeontrain.customcontent.already_on")
                .withStyle(ChatFormatting.GRAY), false);
            return 1;
        }
        source.sendSuccess(() -> Component.translatable(
                suppressed
                    ? "commands.dungeontrain.customcontent.now_off"
                    : "commands.dungeontrain.customcontent.now_on")
            .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }
}
