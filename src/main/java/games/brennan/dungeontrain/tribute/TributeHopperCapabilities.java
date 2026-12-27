package games.brennan.dungeontrain.tribute;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.chest.ChestWrites;
import games.brennan.dungeontrain.portal.tribute.TributeRoomKeys;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.registry.ModBlocks;
import games.brennan.dungeontrain.tribute.stash.TributeStashMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandler;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;

/**
 * Lets a hopper in a tribute room move a dead player's Ender Chest into their Tribute Chest, while they are
 * on their death visit. Vanilla hoppers reach neither block: an Ender Chest is not a container, and the
 * Tribute Chest holds nothing itself ({@code block.tribute.TributeChestBlock}).
 *
 * <p>Both answers are given only for a block inside a death visit's room, and only for that visit's player
 * while they are on this server: the Ender Chest gives out their own live chest, the Tribute Chest takes in
 * to theirs. Anywhere else, and for a room standing on the train, there is no answer and both blocks stay
 * as vanilla leaves them. NeoForge's hopper asks afresh for every transfer, so a visit ending stops it.</p>
 *
 * <p>On the live train a tribute room's hoppers do nothing at all ({@link TributeRoomHoppers}): hoppers
 * work there only while you're dead.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class TributeHopperCapabilities {

    private TributeHopperCapabilities() {}

    @SubscribeEvent
    public static void register(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, BlockEntityType.ENDER_CHEST,
            (chest, side) -> enderChestAt(chest.getLevel(), chest.getBlockPos()));
        event.registerBlock(Capabilities.ItemHandler.BLOCK,
            (level, pos, state, blockEntity, side) -> tributeChestAt(level, pos),
            ModBlocks.TRIBUTE_CHEST.get());
    }

    @Nullable
    private static IItemHandler enderChestAt(@Nullable Level level, BlockPos pos) {
        ServerPlayer visitor = visitorAt(level, pos);
        if (visitor == null) return null;
        // No hopper ever carries a Cosmic Apple out of an Ender Chest: any there goes first.
        games.brennan.dungeontrain.item.CosmicAppleEnderChestSweep.clean(visitor);
        return new EnderChestHopperOutput(visitor.getEnderChestInventory(),
            take -> ChestWrites.write(visitor, "hopper", take));
    }

    @Nullable
    private static IItemHandler tributeChestAt(Level level, BlockPos pos) {
        ServerPlayer visitor = visitorAt(level, pos);
        if (visitor == null) return null;
        return new TributeChestHopperInput(visitor, TributeRoomKeys.keyFor((ServerLevel) level, visitor));
    }

    /** Whether {@code pos} is an Ender Chest that hoppers can pull a death visitor's items from. */
    static boolean isVisitedEnderChest(Level level, BlockPos pos) {
        return !TributeRoomVisitSessions.isEmpty()
            && level.getBlockState(pos).is(Blocks.ENDER_CHEST)
            && visitorAt(level, pos) != null;
    }

    /** The player whose death visit's room holds {@code pos}, when they are here in the same level. */
    @Nullable
    private static ServerPlayer visitorAt(@Nullable Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server) || TributeRoomVisitSessions.isEmpty()) return null;
        UUID owner = ownerOf(roomsByVisitor(), pos);
        if (owner == null) return null;
        ServerPlayer player = server.getServer().getPlayerList().getPlayer(owner);
        if (player == null || player.serverLevel() != server) return null;
        // Looking at both chests on their way out: a hopper would empty one under their mouse.
        return player.containerMenu instanceof TributeStashMenu ? null : player;
    }

    private static Map<UUID, BoundingBox> roomsByVisitor() {
        Map<UUID, BoundingBox> rooms = new java.util.HashMap<>();
        for (Map.Entry<UUID, TributeRoomVisitSessions.Session> e : TributeRoomVisitSessions.entries()) {
            rooms.put(e.getKey(), e.getValue().room());
        }
        return rooms;
    }

    /** Pure: whose room holds {@code pos}, or null for none. Visit rooms never overlap. */
    @Nullable
    static UUID ownerOf(Map<UUID, BoundingBox> rooms, BlockPos pos) {
        for (Map.Entry<UUID, BoundingBox> e : rooms.entrySet()) {
            if (e.getValue().isInside(pos)) return e.getKey();
        }
        return null;
    }
}
