package games.brennan.dungeontrain.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.narrative.FlowerTributePool;
import games.brennan.dungeontrain.train.memorial.MemorialRooms;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.joml.Vector3d;

import java.util.List;

/**
 * {@code /dungeontrain debug memorial}: try the Live chat's memorial rooms without a relay.
 * <ul>
 *   <li>{@code add <flowers> [mushrooms]}: owe you a made-up one (dev builds). It goes in the next pen carriage built ahead.</li>
 *   <li>{@code goto}: stand just inside yours (dev builds).</li>
 *   <li>{@code status}: how many you are owed, and every room standing.</li>
 * </ul>
 */
final class MemorialDebugCommand {

    private static final int MAX_FLOWERS = 200;

    private MemorialDebugCommand() {}

    static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("memorial")
            .then(Commands.literal("add")
                .then(Commands.argument("flowers", IntegerArgumentType.integer(0, MAX_FLOWERS))
                    .executes(ctx -> add(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "flowers"), 0))
                    .then(Commands.argument("mushrooms", IntegerArgumentType.integer(0, MAX_FLOWERS))
                        .executes(ctx -> add(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "flowers"),
                            IntegerArgumentType.getInteger(ctx, "mushrooms"))))))
            .then(Commands.literal("goto").executes(ctx -> goTo(ctx.getSource())))
            .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())));
    }

    private static int add(CommandSourceStack source, int flowers, int mushrooms) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (refuseRelease(source)) return 0;
        if (flowers + mushrooms == 0) {
            source.sendFailure(Component.literal("A memorial needs at least one flower or mushroom."));
            return 0;
        }
        int now = FlowerTributePool.addDevStub(player, flowers, mushrooms);
        source.sendSuccess(() -> Component.literal("Owed a memorial of " + flowers + " flowers and " + mushrooms + " mushrooms (" + now + " owed)."), false);
        return now;
    }

    private static int goTo(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (refuseRelease(source)) return 0;
        Vector3d door = MemorialRooms.doorOf(player.serverLevel(), player.getUUID());
        if (door == null) {
            source.sendFailure(Component.literal("No memorial of yours is standing in a loaded carriage."));
            return 0;
        }
        player.teleportTo(door.x, door.y, door.z);
        return 1;
    }

    private static int status(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        int owed = player == null ? 0 : FlowerTributePool.waiting(player.getUUID()).size();
        List<String> rooms = MemorialRooms.describe();
        source.sendSuccess(() -> Component.literal("Memorials owed to you: " + owed + ". Rooms standing: "
            + (rooms.isEmpty() ? "none" : String.join("; ", rooms))), false);
        return rooms.size();
    }

    private static boolean refuseRelease(CommandSourceStack source) {
        if (DungeonTrain.isDevBuild()) return false;
        source.sendFailure(Component.literal("Test memorials are for dev builds only."));
        return true;
    }
}
