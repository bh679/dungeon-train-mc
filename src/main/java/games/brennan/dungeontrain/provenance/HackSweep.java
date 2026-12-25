package games.brennan.dungeontrain.provenance;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.chest.ChestWrites;
import games.brennan.dungeontrain.compat.BackpackContents;
import games.brennan.dungeontrain.hack.HackContainerCheck;
import games.brennan.dungeontrain.hack.HackReports;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Finds hacked items ({@link HackRule}) the moment they are in a fair-play player's possession: once a
 * second over every online player's inventory, Edible Backpacks slots, cursor and ender chest, beside
 * {@link ProvenanceSweep}, and inside the shulker boxes, bundles and backpacks there. Items going through a
 * hopper are checked as they move ({@link #checkPassing}). A find is
 * flagged through the installed {@link FlagSink} and announced with a {@link HackedItemDetectedEvent}.
 *
 * <p>Players in Free Play, creative or a perk Test world are never checked
 * ({@link RunIntegrity#isOffRecord}): spawning god gear there is allowed, and Dungeon Train already keeps
 * it apart (Free Play echoes, the creative ender chest). An item that leaks into fair play is caught
 * as soon as a fair-play player holds it.</p>
 *
 * <p>No-throw: a failure leaves every item as it was.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class HackSweep {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SWEEP_INTERVAL_TICKS = 20;

    /**
     * Where a find is flagged: the hacked-item flag ({@code dungeontrain_hacked}) lives with the flag
     * feature, which installs itself here. Until one is installed the sweep only logs.
     */
    public interface FlagSink {
        /** Whether {@code stack} already carries the hacked flag. */
        boolean isHacked(ItemStack stack);

        /** Flag {@code stack}; idempotent. Returns its hacked id (32 hex), or empty when it could not be flagged. */
        Optional<String> markHacked(ItemStack stack, String reason);

        /** {@link #markHacked(ItemStack, String)}, told who it was found on: an item with no recorded holder is theirs. */
        default Optional<String> markHacked(ItemStack stack, String reason, UUID finder) {
            return markHacked(stack, reason);
        }
    }

    private static volatile FlagSink sink;

    private HackSweep() {}

    /** Installed once by the flag feature. */
    public static void installFlagSink(FlagSink flagSink) {
        sink = flagSink;
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % SWEEP_INTERVAL_TICKS != 0) return;
        FlagSink flags = sink;
        if (flags == null) return;
        try {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (player instanceof FakePlayer || RunIntegrity.isOffRecord(player)) continue;
                checkAll(flags, player, player.getInventory());
                BackpackContents.edit(player, stack -> checkDeep(flags, player, stack));
                ChestWrites.write(player, "hack sweep", () -> checkAll(flags, player, player.getEnderChestInventory()));
                checkDeep(flags, player, player.containerMenu.getCarried());
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] hacked item sweep failed: {}", t.toString());
        }
    }

    /** Every stack in {@code container}, deep; marks it changed when a flag was added. */
    private static void checkAll(FlagSink flags, ServerPlayer holder, Container container) {
        boolean changed = false;
        for (int i = 0; i < container.getContainerSize(); i++) changed |= checkDeep(flags, holder, container.getItem(i));
        if (changed) container.setChanged();
    }

    /**
     * {@link #check} {@code stack} and every item inside it (shulker boxes, bundles, backpacks, nested ones
     * included; flagged copies are written back into the container). True when any flag was added.
     */
    public static boolean checkDeep(FlagSink flags, ServerPlayer holder, ItemStack stack) {
        return HackContainerCheck.checkDeep(stack, flags::isHacked, s -> check(flags, holder, s));
    }

    /**
     * Check a stack going through a hopper, and what it holds, changing it in place. {@code at} is where the
     * hopper is in the world (not a carriage's own coordinates), asked only for a find. Nobody holds the item
     * there, so a find is announced with the closest fair-play player in the level; whoever holds it later is
     * told by the sweep. With no such player it is left for the sweep. An item already flagged is passed over,
     * so one stuck in a hopper is found once. True when a flag was added. Server thread; no-throw.
     */
    public static boolean checkPassing(@Nullable Level level, Supplier<Vec3> at, ItemStack stack) {
        FlagSink flags = sink;
        if (flags == null || stack.isEmpty() || !(level instanceof ServerLevel server)
            || !server.getServer().isSameThread()) return false;
        try {
            return HackContainerCheck.checkDeep(stack, flags::isHacked, s -> {
                if (!findable(flags, s)) return;
                ServerPlayer holder = closestFairPlay(server, at.get());
                if (holder != null) check(flags, holder, s);
            });
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] passing item check failed: {}", t.toString());
            return false;
        }
    }

    /** Whether {@link #check} would flag {@code stack} now. Changes nothing. */
    static boolean findable(FlagSink flags, ItemStack stack) {
        return HackCheck.worthChecking(stack) && !flags.isHacked(stack) && HackCheck.verdict(stack).isPresent();
    }

    private static @Nullable ServerPlayer closestFairPlay(ServerLevel level, Vec3 at) {
        ServerPlayer closest = null;
        for (ServerPlayer player : level.players()) {
            if (player instanceof FakePlayer || RunIntegrity.isOffRecord(player)) continue;
            if (closest == null || player.distanceToSqr(at) < closest.distanceToSqr(at)) closest = player;
        }
        return closest;
    }

    /**
     * Check one stack that just came into {@code holder}'s hands from outside (a market lot, a reported
     * container's contents), now rather than at the next sweep. The stack only: its callers walk inside
     * themselves. Same rules as the sweep: nothing for off-record players; no-throw.
     */
    public static void flagNow(ServerPlayer holder, ItemStack stack) {
        FlagSink flags = sink;
        if (flags == null || holder instanceof FakePlayer || RunIntegrity.isOffRecord(holder)) return;
        try {
            check(flags, holder, stack);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] hacked item check failed: {}", t.toString());
        }
    }

    /**
     * Flag {@code stack} and announce it when it is hacked and not flagged yet. Public for the dev
     * self-test ({@code /dungeontrain debug hack-check}).
     */
    public static void check(FlagSink flags, ServerPlayer holder, ItemStack stack) {
        if (flags.isHacked(stack)) {
            HackReports.onHeld(holder, stack);
            return;
        }
        if (!HackCheck.worthChecking(stack)) return;
        Optional<HackRule.Verdict> verdict = HackCheck.verdict(stack);
        if (verdict.isEmpty()) return;
        Optional<String> id = flags.markHacked(stack, verdict.get().reason().code(), holder.getUUID());
        if (id.isEmpty()) return;
        LOGGER.info("[DungeonTrain] hacked item found on {}: {} ({}{})", holder.getGameProfile().getName(),
            stack.getItem(), verdict.get().detail(), verdict.get().absurd() ? ", absurd" : "");
        NeoForge.EVENT_BUS.post(new HackedItemDetectedEvent(holder, stack, id.get(), verdict.get()));
    }
}
