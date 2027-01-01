package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.engine.EngineBlockEntity;
import games.brennan.dungeontrain.block.engine.EngineFuelTracker;
import games.brennan.dungeontrain.train.SharedBuild;
import games.brennan.dungeontrain.train.SharedCarriageChangeFilter;
import games.brennan.dungeontrain.train.SharedCarriageLookup;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
import games.brennan.dungeontrain.train.StorageContents;
import games.brennan.dungeontrain.train.visits.VisitLog;
import games.brennan.dungeontrain.trainperks.builder.BonusBlocksChest;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorStandItem;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.EndCrystalItem;
import net.minecraft.world.item.HangingEntityItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Writes down what each player does aboard a drifting build, for the Logbook on its Drifting Engine Block
 * ({@link VisitLog}). Carriages and dimensional rooms alike.
 *
 * <p>Coming aboard is reported by {@link SharedCarriageEnterEvents} and {@link SharedRoomEnterEvents}, which
 * already watch for it, and fuel by {@link EngineFuelTracker}. The rest is noticed here. A player without
 * network consent is written down with no name, as their death is.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class VisitEvents {

    /** The storage each player has open, and what was in it then. */
    private static final Map<UUID, OpenStorage> OPEN = new ConcurrentHashMap<>();

    /**
     * {@code build} is held rather than looked up again on close: a room may have moved on by then, and it is
     * the build they opened the storage in that they gave to or took from.
     */
    private record OpenStorage(SharedBuild build, ResourceKey<Level> level, BlockPos pos, Map<String, Integer> items) {}

    private VisitEvents() {}

    /** {@code player} came aboard {@code build}. */
    static void onEnter(ServerPlayer player, SharedBuild build) {
        if (writesDown(player, build)) build.visits().enter(visitor(player), System.currentTimeMillis());
    }

    /** {@code player} changed the coal in one of {@code build}'s engines by {@code delta}. */
    public static void onFuel(ServerPlayer player, SharedBuild build, int delta) {
        if (!writesDown(player, build)) return;
        build.visits().fuel(visitor(player), System.currentTimeMillis(), delta);
        if (delta != 0) noteEdit(player, build);
    }

    /** {@code player} changed {@code build}: its next upload credits them. */
    static void noteEdit(ServerPlayer player, SharedBuild build) {
        if (writesDown(player, build)) build.editors().edited(visitor(player), System.currentTimeMillis());
    }

    /** {@code player} changed what storage in {@code build} holds, and the change is parked. */
    static void noteParked(ServerPlayer player, SharedBuild build) {
        if (writesDown(player, build)) build.editors().parked(visitor(player));
    }

    /** {@code player} wrote on the sign at {@code pos}. Their click was long ago, when the screen opened. */
    public static void onSignWritten(ServerLevel level, BlockPos pos, UUID player) {
        ServerPlayer writer = player == null ? null : level.getServer().getPlayerList().getPlayer(player);
        if (writer != null) noteEdit(writer, EngineFuelTracker.buildAt(level, pos));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onInteractEntity(PlayerInteractEvent.EntityInteract event) {
        onDecor(event.getEntity(), event.getTarget());
    }

    /** Armor stands are dressed through this one. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onInteractEntityAt(PlayerInteractEvent.EntityInteractSpecific event) {
        onDecor(event.getEntity(), event.getTarget());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onAttackEntity(AttackEntityEvent event) {
        onDecor(event.getEntity(), event.getTarget());
    }

    /** A player handled an entity that may be part of a build: a frame, a painting, an armor stand, a minecart. */
    private static void onDecor(Player actor, Entity target) {
        if (!(actor instanceof ServerPlayer player) || !(target.level() instanceof ServerLevel level)) return;
        if (target instanceof Mob || target instanceof Player) return;
        SharedBuild build = EngineFuelTracker.buildAt(level, target.blockPosition());
        if (build == null) build = SharedCarriageLookup.aroundEntity(level, target);
        if (writesDown(player, build)) build.editors().decorTouched(visitor(player));
    }

    /** Items that put a decor entity, not a block, where they are used. */
    private static boolean placesDecor(Item item) {
        return item instanceof HangingEntityItem || item instanceof ArmorStandItem
                || item instanceof EndCrystalItem || item instanceof MinecartItem || item instanceof BoatItem;
    }

    // LOWEST: whatever cancels an edit has run by then.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        // A two-block place (a door, a bed) arrives as a multi-place too, which is this same event: one change.
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getLevel() instanceof ServerLevel level)) return;
        BlockSnapshot before = event.getBlockSnapshot();
        onChange(player, level, event.getPos(), before == null ? Blocks.AIR.defaultBlockState() : before.getState(),
                event.getPlacedBlock());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player) || !(event.getLevel() instanceof ServerLevel level)) return;
        onChange(player, level, event.getPos(), event.getState(), Blocks.AIR.defaultBlockState());
        // Breaking an engine hands back the coal put in it here.
        if (level.getBlockEntity(event.getPos()) instanceof EngineBlockEntity engine) {
            SharedBuild build = EngineFuelTracker.buildAt(level, event.getPos());
            if (build != null) onFuel(player, build, engine.banked() - engine.coal());
        }
    }

    private static void onChange(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState from, BlockState to) {
        if (!SharedCarriageChangeFilter.isBuildChange(from, to, true)) return;
        SharedBuild build = EngineFuelTracker.buildAt(level, pos);
        if (!writesDown(player, build)) return;
        boolean placed = !to.isAir();
        String id = BuiltInRegistries.BLOCK.getKey((placed ? to : from).getBlock()).toString();
        noteEdit(player, build);
        build.visits().block(visitor(player), System.currentTimeMillis(), placed, id, build.areaAt(pos));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getLevel() instanceof ServerLevel level)) return;
        SharedBuild build = EngineFuelTracker.buildAt(level, event.getPos());
        if (!writesDown(player, build)) return;
        build.editors().touched(visitor(player), System.currentTimeMillis());
        if (placesDecor(event.getItemStack().getItem())) build.editors().decorTouched(visitor(player));
        BlockEntity be = level.getBlockEntity(event.getPos());
        // The engine's coal is counted as fuel, and a Bonus Blocks chest never travels with the build.
        if (be == null || be instanceof EngineBlockEntity || BonusBlocksChest.isBonusChest(be)) return;
        if (StorageContents.read(level, event.getPos()) == null) return;
        OPEN.put(player.getUUID(), new OpenStorage(build, level.dimension(), event.getPos().immutable(),
                counts(level, event.getPos())));
    }

    @SubscribeEvent
    public static void onContainerClose(PlayerContainerEvent.Close event) {
        if (event.getEntity() instanceof ServerPlayer player) settle(player);
    }

    // HIGHEST: the last player leaving hands the carriage back, visits and all.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) settle(player);
    }

    /** Write down what {@code player} left in or took from the storage they have open, once. */
    static void settle(ServerPlayer player) {
        OpenStorage open = OPEN.remove(player.getUUID());
        if (open == null || player.getServer() == null || !writesDown(player, open.build())) return;
        ServerLevel level = player.getServer().getLevel(open.level());
        // Gone or not loaded: nothing to compare with, and "all taken" would be a guess.
        if (level == null || !level.isLoaded(open.pos()) || StorageContents.read(level, open.pos()) == null) return;
        open.build().visits().items(visitor(player), System.currentTimeMillis(),
                net(open.items(), counts(level, open.pos())));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) return;
        settle(player);
        SharedBuild build = buildAround(level, player);
        if (!writesDown(player, build)) return;
        Entity killer = event.getSource().getEntity();
        String id = killer == null || killer instanceof Player ? ""
                : BuiltInRegistries.ENTITY_TYPE.getKey(killer.getType()).toString();
        build.visits().death(visitor(player), System.currentTimeMillis(), id);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        OPEN.clear();
    }

    /** The build {@code player} is in: the carriage underfoot or around them, else the room. */
    private static SharedBuild buildAround(ServerLevel level, ServerPlayer player) {
        SharedBuild under = SharedCarriageLookup.byEntity(level, player);
        if (under != null) return under;
        SharedBuild around = SharedCarriageLookup.aroundEntity(level, player);
        if (around != null || SharedRoomRegistry.isEmpty()) return around;
        Integer pair = PortalCarriageEvents.portalRoomBodyPairKey(DungeonTrainWorldData.get(level).dims(),
                player.getX(), player.getY(), player.getZ());
        return pair == null ? null : SharedRoomRegistry.byPair(pair);
    }

    private static boolean writesDown(ServerPlayer player, SharedBuild build) {
        return build != null && !build.isCulled() && !player.isSpectator() && !(player instanceof FakePlayer);
    }

    static VisitLog.Visitor visitor(ServerPlayer player) {
        return new VisitLog.Visitor(player.getUUID(),
                SharedCarriageGate.canContribute(player) ? player.getGameProfile().getName() : "");
    }

    private static Map<String, Integer> counts(Level level, BlockPos pos) {
        Map<String, Integer> out = new HashMap<>();
        for (ItemStack stack : StorageContents.stacks(level, pos)) {
            if (!stack.isEmpty()) out.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount(), Integer::sum);
        }
        return out;
    }

    /** What {@code after} holds more (or, negative, less) of than {@code before}. Pure. */
    static Map<String, Integer> net(Map<String, Integer> before, Map<String, Integer> after) {
        Map<String, Integer> out = new HashMap<>(after);
        before.forEach((id, n) -> out.merge(id, -n, Integer::sum));
        out.values().removeIf(n -> n == 0);
        return Map.copyOf(out);
    }
}
