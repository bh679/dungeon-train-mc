package games.brennan.dungeontrain.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.chat.ChatSpawn;
import games.brennan.dungeontrain.net.LiveChatSpawnPacket;
import games.brennan.dungeontrain.train.chatplant.ChatPlantGrower;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;

import java.util.Arrays;

/**
 * {@code /dungeontrain debug chat-spawn <what> <name>}: as if {@code name} had sent that emoji in your Live chat, without
 * being on air (dev builds).
 */
final class ChatSpawnDebugCommand {

    private ChatSpawnDebugCommand() {}

    static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("chat-spawn")
            .then(Commands.argument("what", StringArgumentType.word())
                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(Arrays.stream(ChatSpawn.values()).map(Enum::name), b))
                .then(Commands.argument("name", StringArgumentType.greedyString())
                    .executes(ctx -> send(ctx.getSource(), StringArgumentType.getString(ctx, "what"), StringArgumentType.getString(ctx, "name")))));
    }

    private static int send(CommandSourceStack source, String what, String name) throws CommandSyntaxException {
        if (!DungeonTrain.isDevBuild()) {
            source.sendFailure(Component.literal("Test chat is for dev builds only."));
            return 0;
        }
        ChatSpawn spawn = Arrays.stream(ChatSpawn.values()).filter(s -> s.name().equalsIgnoreCase(what)).findFirst().orElse(null);
        if (spawn == null) {
            source.sendFailure(Component.literal("Unknown: " + what));
            return 0;
        }
        String clipped = LiveChatSpawnPacket.clip(name);
        boolean taken = ChatPlantGrower.offer(source.getPlayerOrException(), new LiveChatSpawnPacket("test:" + clipped, clipped, spawn));
        source.sendSuccess(() -> Component.literal(taken ? spawn + " from " + clipped + " is on its way." : "Ignored: " + clipped + " has to wait."), false);
        return taken ? 1 : 0;
    }
}
