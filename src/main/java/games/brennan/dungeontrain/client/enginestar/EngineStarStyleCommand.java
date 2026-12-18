package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.host.PerksHost;
import games.brennan.dungeontrain.perks.PerksMod;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

import java.util.Arrays;

/**
 * Dev builds only: {@code /dungeontrain-debug-enginestar-style <style>} switches how the Engine Star's
 * stars are painted ({@link EngineStarStyle}); with no style it lists them and says which is on.
 * Client-side, this client's drawing only. Not saved: a restart is back on the default.
 */
@EventBusSubscriber(modid = PerksMod.MOD_ID, value = Dist.CLIENT)
public final class EngineStarStyleCommand {

    public static final String ROOT = "dungeontrain-debug-enginestar-style";

    private EngineStarStyleCommand() {}

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        if (!PerksHost.get().isDevBuild()) return;
        event.getDispatcher().register(Commands.literal(ROOT)
            .executes(ctx -> report(ctx.getSource()))
            .then(Commands.argument("style", StringArgumentType.word())
                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(
                    Arrays.stream(EngineStarStyle.values()).map(EngineStarStyle::id), b))
                .executes(ctx -> {
                    EngineStarStyle style = EngineStarStyle.byId(StringArgumentType.getString(ctx, "style"));
                    if (style == null) {
                        ctx.getSource().sendFailure(Component.literal("No such style. " + list()));
                        return 0;
                    }
                    EngineStarClient.setStyle(style);
                    return report(ctx.getSource());
                })));
    }

    private static int report(CommandSourceStack source) {
        source.sendSystemMessage(Component.literal("Engine Star style: " + EngineStarClient.style().id() + ". " + list())
            .withStyle(ChatFormatting.AQUA));
        return 1;
    }

    private static String list() {
        return "Styles: " + String.join(", ", Arrays.stream(EngineStarStyle.values()).map(EngineStarStyle::id).toList());
    }
}
