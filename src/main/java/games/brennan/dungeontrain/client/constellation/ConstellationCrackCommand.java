package games.brennan.dungeontrain.client.constellation;

import com.mojang.brigadier.arguments.FloatArgumentType;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/**
 * Dev builds only: {@code /dungeontrain-debug-constellation-crack-speed <x>} sets how fast the
 * constellation patch's crack opening plays (1 is the designed pace, 0.5 half speed); with no number it
 * says the current speed. Client-side, not persisted; a restart is back on 1.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ConstellationCrackCommand {

    public static final String ROOT = "dungeontrain-debug-constellation-crack-speed";

    private ConstellationCrackCommand() {}

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        if (!DungeonTrain.isDevBuild()) return;
        event.getDispatcher().register(Commands.literal(ROOT)
            .executes(ctx -> report(ctx.getSource()))
            .then(Commands.argument("speed", FloatArgumentType.floatArg(0.05f, 20f))
                .executes(ctx -> {
                    ConstellationCrack.setSpeed(FloatArgumentType.getFloat(ctx, "speed"));
                    return report(ctx.getSource());
                })));
    }

    private static int report(CommandSourceStack source) {
        source.sendSystemMessage(Component.literal("Constellation crack speed: " + ConstellationCrack.speed() + "x")
            .withStyle(ChatFormatting.AQUA));
        return 1;
    }
}
