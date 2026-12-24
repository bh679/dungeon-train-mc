package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.compat.vista.TvBlocks;
import games.brennan.dungeontrain.compat.vista.TvGrid;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

/**
 * Looking at a placed TV that shows the Live Feed puts the player in Live chat ({@link LiveChatBridge}),
 * with no TV on their head.
 *
 * <p>A look counts when the crosshair, out to {@link #REACH} blocks, is on any block of a screen whose
 * master is switched on and tuned with a Live Feed Cassette; which cassette says which stream's room.
 * Looking away leaves at once, except while the chat box is open: a line being typed is not cut off by
 * the crosshair drifting ({@link #hold}).</p>
 *
 * <p>The first line sent this way, per TV, earns a tip to wear a TV ({@link #claimTip}) until the player
 * has ever worn one. Which TVs have tipped is session memory; "has worn one" is saved
 * ({@code LiveFeedClientConfig#wornTv}). Client thread only.</p>
 */
final class LiveTvLook {

    /** How far a look reaches: the Live Eye aerial's ({@link LiveHeadpieceAntenna}). */
    static final double REACH = 32.0;

    /** The screen looked at: its master block, and which stream (1 or 2) it is tuned to. */
    record Look(BlockPos master, int stream) {}

    @Nullable private static Look current;
    private static final Set<BlockPos> tipped = new HashSet<>();

    private LiveTvLook() {}

    /** The look in force this tick, or null. */
    @Nullable
    static Look current() {
        return current;
    }

    /**
     * The look in force: what the crosshair is on now, else the look already held while the chat box
     * stays open. Pure.
     */
    @Nullable
    static Look hold(@Nullable Look seen, @Nullable Look held, boolean chatOpen) {
        if (seen != null) return seen;
        return chatOpen ? held : null;
    }

    /** Whether a line sent by looking at a TV shows the tip: never once a TV has been worn, once per TV. Pure. */
    static boolean tipDue(boolean wornTv, boolean tippedForThisTv) {
        return !wornTv && !tippedForThisTv;
    }

    /** One tick. {@code watching} false (streaming, or a TV already worn) drops any look. */
    @Nullable
    static Look tick(Minecraft mc, boolean watching) {
        if (!watching || mc.player == null || mc.level == null) {
            current = null;
            return null;
        }
        current = hold(seen(mc.player), current, mc.screen instanceof ChatScreen);
        return current;
    }

    /** A line went out through {@code look}: true when the tip should show, and it is then spent for that TV. */
    static boolean claimTip(Look look, boolean wornTv) {
        if (!tipDue(wornTv, tipped.contains(look.master()))) return false;
        tipped.add(look.master());
        return true;
    }

    /** Logout: every TV may tip again next session. */
    static void reset() {
        current = null;
        tipped.clear();
    }

    /** The lit Live TV under {@code player}'s crosshair, or null. */
    @Nullable
    private static Look seen(Player player) {
        HitResult hit = player.pick(REACH, 1.0f, false);
        if (hit.getType() != HitResult.Type.BLOCK || !(hit instanceof BlockHitResult block)) return null;
        Level level = player.level();
        BlockPos pos = block.getBlockPos();
        if (!TvBlocks.isTelevision(level.getBlockState(pos))) return null;
        for (BlockPos tile : TvGrid.tiles(level, pos)) {
            if (!TvGrid.isMaster(level.getBlockState(tile))) continue;
            if (!TvGrid.isLitMaster(level, tile)) return null;
            if (!(level.getBlockEntity(tile) instanceof Container tuner) || tuner.getContainerSize() < 1) return null;
            ItemStack cassette = tuner.getItem(0);
            if (!TvBlocks.isLiveCassette(cassette)) return null;
            return new Look(tile.immutable(), TvBlocks.isSecondCassette(cassette) ? 2 : 1);
        }
        return null;
    }
}
