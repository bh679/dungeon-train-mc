package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Blocks a visitor placed in somebody else's tribute room on the train. Each one cracks for
 * {@link #SELF_MINE_TICKS}, then mines itself and drops as the block it was, so the room ends up as its
 * owner left it. Only the visitor who placed one may mine it sooner ({@code TributeRoomGuard}).
 *
 * <p>Server memory only: ten seconds is too short to be worth a file. A room about to be erased, and a
 * server stopping, mine theirs at once.</p>
 */
public final class TributeRoomGuestBlocks {

    /** How long a visitor's block stands. */
    public static final int SELF_MINE_TICKS = 200;
    /** The crack has ten stages, 0 to 9. */
    private static final int CRACK_STAGES = 10;

    /**
     * One cell. {@code others}: the rest of what was placed with it (a door's other half), which goes when it
     * does. {@code drops}: whether this cell gives the item back; one cell of a placement does, unless its
     * placer was in creative.
     */
    private record Guest(UUID placer, Block block, long placedTick, boolean drops, int crackId, List<BlockPos> others) {}

    private static final Map<GlobalPos, Guest> GUESTS = new ConcurrentHashMap<>();
    /** Crack ids are entity ids to the client: negative ones never meet a real entity's. */
    private static int nextCrackId = -1_000_000;

    private TributeRoomGuestBlocks() {}

    /** The crack stage {@code age} ticks after placing: 0 at once, 9 just before it goes. Pure. */
    static int crackStage(long age) {
        return (int) Math.max(0, Math.min(CRACK_STAGES - 1, age * CRACK_STAGES / SELF_MINE_TICKS));
    }

    /** Whether a block placed at {@code placedTick} is due at {@code now}. Pure. */
    static boolean due(long placedTick, long now) {
        return now - placedTick >= SELF_MINE_TICKS;
    }

    /**
     * {@code player} placed one thing over {@code cells} (one cell, or a door's two) in a room that is not
     * theirs. The first cell gives the item back.
     */
    public static void add(ServerLevel level, List<BlockPos> cells, ServerPlayer player) {
        long now = level.getServer().getTickCount();
        for (int i = 0; i < cells.size(); i++) {
            BlockPos pos = cells.get(i).immutable();
            List<BlockPos> others = cells.stream().filter(c -> !c.equals(pos)).map(BlockPos::immutable).toList();
            GUESTS.put(GlobalPos.of(level.dimension(), pos), new Guest(player.getUUID(), level.getBlockState(pos).getBlock(),
                now, i == 0 && !player.isCreative(), nextCrackId--, others));
        }
    }

    /** Whether the block at {@code pos} is one {@code player} placed as a visitor, and still stands. */
    public static boolean placedBy(ServerLevel level, BlockPos pos, ServerPlayer player) {
        if (GUESTS.isEmpty()) return false;
        Guest guest = GUESTS.get(GlobalPos.of(level.dimension(), pos));
        return guest != null && guest.placer.equals(player.getUUID()) && level.getBlockState(pos).is(guest.block);
    }

    /** Whether a visitor's block stands at {@code pos}. */
    public static boolean isGuestBlock(ServerLevel level, BlockPos pos) {
        if (GUESTS.isEmpty()) return false;
        Guest guest = GUESTS.get(GlobalPos.of(level.dimension(), pos));
        return guest != null && level.getBlockState(pos).is(guest.block);
    }

    /** Every tick: deepen each block's crack, and mine the ones whose time is up. */
    public static void tick(MinecraftServer server) {
        if (GUESTS.isEmpty()) return;
        long now = server.getTickCount();
        for (Iterator<Map.Entry<GlobalPos, Guest>> it = GUESTS.entrySet().iterator(); it.hasNext();) {
            Map.Entry<GlobalPos, Guest> entry = it.next();
            Guest guest = entry.getValue();
            ServerLevel level = server.getLevel(entry.getKey().dimension());
            BlockPos pos = entry.getKey().pos();
            if (level == null || !level.isLoaded(pos) || !level.getBlockState(pos).is(guest.block)) {
                // Mined by its placer, or gone with its other half: nothing left to do.
                if (level != null) level.destroyBlockProgress(guest.crackId, pos, -1);
                it.remove();
                continue;
            }
            long age = now - guest.placedTick;
            if (due(guest.placedTick, now)) {
                it.remove();
                mine(level, pos, guest);
            } else if (age % (SELF_MINE_TICKS / CRACK_STAGES) == 0) {
                level.destroyBlockProgress(guest.crackId, pos, crackStage(age));
            }
        }
    }

    /** The room in {@code standing} is about to be erased: its visitors' blocks go now. */
    static void mineAllIn(MinecraftServer server, TributeRoomRegistry.Standing standing) {
        if (GUESTS.isEmpty()) return;
        ServerLevel level = server.getLevel(standing.dimension());
        for (Iterator<Map.Entry<GlobalPos, Guest>> it = GUESTS.entrySet().iterator(); it.hasNext();) {
            Map.Entry<GlobalPos, Guest> entry = it.next();
            if (!entry.getKey().dimension().equals(standing.dimension()) || !standing.room().isInside(entry.getKey().pos())) continue;
            it.remove();
            if (level != null && level.getBlockState(entry.getKey().pos()).is(entry.getValue().block)) {
                mine(level, entry.getKey().pos(), entry.getValue());
            }
        }
    }

    /** Server stopping: nothing a visitor placed is left in the world. */
    public static void mineAll(MinecraftServer server) {
        for (Iterator<Map.Entry<GlobalPos, Guest>> it = GUESTS.entrySet().iterator(); it.hasNext();) {
            Map.Entry<GlobalPos, Guest> entry = it.next();
            it.remove();
            ServerLevel level = server.getLevel(entry.getKey().dimension());
            if (level != null && level.isLoaded(entry.getKey().pos()) && level.getBlockState(entry.getKey().pos()).is(entry.getValue().block)) {
                mine(level, entry.getKey().pos(), entry.getValue());
            }
        }
    }

    public static void clear() {
        GUESTS.clear();
    }

    /**
     * Take the block out with its break sound and particles, and the rest of what was placed with it. The
     * item comes back as the block it was (glass and ender chests whole), once for the whole placement,
     * whichever of its cells came due first. What the room's owner stood on it may have come loose with it,
     * so their room is saved again ({@link TributeRoomLiveEdits#onNeighbourGone}).
     */
    private static void mine(ServerLevel level, BlockPos pos, Guest guest) {
        level.destroyBlockProgress(guest.crackId, pos, -1);
        boolean drops = guest.drops;
        level.destroyBlock(pos, false);
        for (BlockPos other : guest.others) {
            Guest rest = GUESTS.remove(GlobalPos.of(level.dimension(), other));
            if (rest == null) continue;
            drops |= rest.drops;
            level.destroyBlockProgress(rest.crackId, other, -1);
            if (level.getBlockState(other).is(rest.block)) level.setBlock(other, level.getFluidState(other).createLegacyBlock(), Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
        }
        ItemStack back = new ItemStack(guest.block.asItem());
        if (drops && !back.isEmpty()) Block.popResource(level, pos, back);
        TributeRoomRegistry.Standing standing = TributeRoomRegistry.at(level.dimension(), pos);
        if (standing != null) TributeRoomLiveEdits.onNeighbourGone(level, standing);
    }
}
