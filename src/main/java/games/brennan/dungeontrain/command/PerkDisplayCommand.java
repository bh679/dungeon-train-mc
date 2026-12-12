package games.brennan.dungeontrain.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.ArgumentBuilder;
import games.brennan.dungeontrain.perks.PerkDisplay;
import games.brennan.dungeontrain.perks.PerkDisplayMode;
import games.brennan.dungeontrain.perks.PerksGate;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /perks [2d|3d|sky|auto]}: how a cosmic apple shows the perks ({@link PerkDisplay}). With no
 * word it says the current choice. Any player, any game mode, and it never puts a run into Free Play
 * ({@code cheat/CommandAllowlist}); kept out of tab completion by {@code cheat/HiddenCommands}. The
 * same words work under {@code /dungeontrain perks} for operators.
 */
public final class PerkDisplayCommand {

    static final String KEY_PREFIX = "commands.dungeontrain.perks.display.";

    private PerkDisplayCommand() {}

    /** Standalone player-facing {@code /perks}. */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(withModes(Commands.literal("perks").requires(s -> true)));
    }

    /** Add the no-word query and one literal per mode to {@code node}. */
    public static <T extends ArgumentBuilder<CommandSourceStack, T>> T withModes(T node) {
        node.executes(ctx -> show(ctx.getSource()));
        for (PerkDisplayMode mode : PerkDisplayMode.values()) {
            node.then(Commands.literal(mode.id()).executes(ctx -> set(ctx.getSource(), mode)));
        }
        return node;
    }

    private static int set(CommandSourceStack source, PerkDisplayMode mode) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        if (!PerksGate.isOn()) {
            source.sendFailure(Component.translatable("commands.dungeontrain.perks.off"));
            return 0;
        }
        PerkDisplay.set(player, mode);
        Component msg = mode == PerkDisplayMode.AUTO
            ? Component.translatable(KEY_PREFIX + "set_auto", modeName(PerkDisplay.resolve(player)))
            : Component.translatable(KEY_PREFIX + "set", modeName(mode));
        source.sendSuccess(() -> msg.copy().withStyle(ChatFormatting.LIGHT_PURPLE), false);
        return 1;
    }

    private static int show(CommandSourceStack source) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        if (!PerksGate.isOn()) {
            source.sendFailure(Component.translatable("commands.dungeontrain.perks.off"));
            return 0;
        }
        boolean auto = PerkDisplay.setting(player) == PerkDisplayMode.AUTO;
        Component msg = Component.translatable(KEY_PREFIX + (auto ? "current_auto" : "current"),
            modeName(PerkDisplay.resolve(player)));
        source.sendSuccess(() -> msg.copy().withStyle(ChatFormatting.LIGHT_PURPLE), false);
        return 1;
    }

    private static ServerPlayer player(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) source.sendFailure(Component.translatable(KEY_PREFIX + "player_only"));
        return player;
    }

    /** The view's name, for the messages: never {@link PerkDisplayMode#AUTO}. */
    static Component modeName(PerkDisplayMode mode) {
        return Component.translatable(KEY_PREFIX + "mode." + mode.id());
    }
}
