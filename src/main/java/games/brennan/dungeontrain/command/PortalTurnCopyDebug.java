package games.brennan.dungeontrain.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.event.PortalCarriageEvents;
import games.brennan.dungeontrain.portal.PortalCarriageBuilder;
import games.brennan.dungeontrain.portal.PortalStructure;
import games.brennan.dungeontrain.portal.PortalTestSession;
import games.brennan.dungeontrain.portal.PortalTurnedCopies;
import games.brennan.dungeontrain.train.CarriageBlockSnapshot;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /dungeontrain debug portal turn-copy}: captures the room the player stands in, turns it half
 * a circle and hands it to the next dimensional carriage that has no room yet, which then stands it
 * in place of its own. Lets a turned copy be walked in one world, with nothing sent anywhere. Dev
 * builds only.
 */
final class PortalTurnCopyDebug {

    private PortalTurnCopyDebug() {}

    static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("portal")
            .requires(src -> DungeonTrain.isDevBuild())
            .then(Commands.literal("turn-copy").executes(ctx -> turnCopy(ctx.getSource())));
    }

    private static int turnCopy(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("Run this as a player standing in a room."));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        CarriageDims dims = DungeonTrainWorldData.get(level).dims();
        // A room under test (/dungeontrain portal test) stands outside the pairs' own map.
        PortalTestSession.Session test = PortalTestSession.get(player.getUUID());
        Integer pairKey = test != null ? Integer.valueOf(PortalTestSession.PAIR_KEY)
            : PortalCarriageEvents.portalStructurePairKey(dims, player.getX(), player.getY(), player.getZ());
        PortalStructure structure = test != null ? test.structure()
            : pairKey == null ? null : PortalCarriageEvents.standingStructure(pairKey);
        if (structure == null) {
            source.sendFailure(Component.literal("You are not standing in a room."));
            return 0;
        }
        BlockPos roomOrigin = structure.roomOrigin(dims, PortalCarriageBuilder.layoutFor(dims, structure.kind()));
        CarriageBlockSnapshot.Captured captured = CarriageBlockSnapshot.captureLevel(level, roomOrigin,
            structure.roomSize(), level.registryAccess(), DungeonTrainConfig.getSharedCarriageMaxEntities());
        PortalTurnedCopies.Verdict verdict = PortalTurnedCopies.offerToNext(level, pairKey, structure.roomName(),
            structure.settings(), captured.tag(), player.getUUID().toString().replace("-", ""));
        if (!verdict.accepted()) {
            source.sendFailure(Component.literal("Room '" + structure.roomName() + "' of pair " + pairKey
                + " was not copied: " + verdict.refusal().why() + "."));
            return 0;
        }
        int cells = captured.tag().getList("cells", net.minecraft.nbt.Tag.TAG_COMPOUND).size();
        int ents = captured.tag().getList("ents", net.minecraft.nbt.Tag.TAG_COMPOUND).size();
        source.sendSuccess(() -> Component.literal("Captured '" + structure.roomName() + "' of pair " + pairKey
            + " (" + cells + " blocks, " + ents + " entities). The next room to be stamped is its turned copy."), false);
        return 1;
    }
}
