package games.brennan.dungeontrain.train.chatplant;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.chat.ChatSpawn;
import games.brennan.dungeontrain.net.LiveChatPlantsPacket;
import games.brennan.dungeontrain.net.LiveChatSpawnPacket;
import games.brennan.dungeontrain.player.LiveStreamers;
import games.brennan.dungeontrain.portal.PortalCarriageSelection;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.train.CarriagePlacer;
import games.brennan.dungeontrain.train.MobBreakContext;
import games.brennan.dungeontrain.train.PendingContentsFill;
import games.brennan.dungeontrain.train.PlayerMobBehindSpawner;
import games.brennan.dungeontrain.train.TrainTransformProvider;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.train.chatplant.ChatPlantQueue.Entry;
import games.brennan.dungeontrain.train.chatplant.ChatPlantQueue.Standing;
import games.brennan.dungeontrain.train.chatplant.PlantSpots.Spot;
import games.brennan.dungeontrain.train.chatplant.PlantSpots.Spots;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Plants what the Live chat sends on the train ahead of the streamer: on the nearest free dirt or grass in the first
 * {@link #CARRIAGES} carriages whose mobs have not come yet, or in a pot by the wall when there is none. With none
 * built, it waits. Lanterns and such go by the wall too, and animals come with the carriage's own mobs. Its sender's next one waits for this one to be passed ({@link ChatPlantQueue}).
 *
 * <p>Placed as a mob's block is, so no shared copy of a carriage ever carries it. Dimensional carriages are left out.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ChatPlantGrower {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How many carriages are searched for soil before a pot is used. */
    static final int CARRIAGES = 5;
    private static final int PER_SCAN = 4;

    /** One snowman for a whole chat this often. */
    static final long SNOWMAN_EVERY_TICKS = 5 * 60 * 20;

    private static final Map<UUID, ChatPlantQueue> BY_STREAMER = new HashMap<>();
    /** The server tick each streamer's last snowman was sent at. Kept when they go off air. */
    private static final Map<UUID, Integer> LAST_SNOWMAN = new HashMap<>();

    private ChatPlantGrower() {}

    public static void onChat(ServerPlayer streamer, LiveChatSpawnPacket packet) {
        if (LiveStreamers.isStreamer(streamer.getServer(), streamer.getUUID())) offer(streamer, packet);
    }

    /** Whether it was taken: not while the sender's last one is still ahead, or a snowman came lately. */
    public static boolean offer(ServerPlayer streamer, LiveChatSpawnPacket packet) {
        int now = streamer.getServer().getTickCount();
        boolean snowman = packet.spawn().isSnowman();
        if (snowman && !snowmanDue(LAST_SNOWMAN.get(streamer.getUUID()), now)) return false;
        boolean taken = BY_STREAMER.computeIfAbsent(streamer.getUUID(), k -> new ChatPlantQueue())
            .offer(packet.sender(), PlantNames.shown(packet.name()), packet.spawn());
        if (taken && snowman) LAST_SNOWMAN.put(streamer.getUUID(), now);
        if (taken) tellWaiting(streamer);
        return taken;
    }

    /** The streamer's client learns who has to wait, for the relay to answer them. */
    private static void tellWaiting(ServerPlayer streamer) {
        ChatPlantQueue queue = BY_STREAMER.get(streamer.getUUID());
        PacketDistributor.sendToPlayer(streamer, new LiveChatPlantsPacket(queue == null ? List.of() : queue.senders(),
            snowmanTicksLeft(LAST_SNOWMAN.get(streamer.getUUID()), streamer.getServer().getTickCount())));
    }

    static int snowmanTicksLeft(@Nullable Integer last, int now) {
        return last == null ? 0 : (int) Math.clamp(SNOWMAN_EVERY_TICKS - (now - last), 0, SNOWMAN_EVERY_TICKS);
    }

    static boolean snowmanDue(@Nullable Integer last, int now) {
        return last == null || now - last >= SNOWMAN_EVERY_TICKS;
    }

    /** {@code streamer} went off air: nothing more grows, and everyone starts afresh next time. */
    public static void forget(UUID streamer) {
        BY_STREAMER.remove(streamer);
    }

    /** Every boarding scan, for each player on the train. */
    public static void tick(ServerLevel level, List<Trains.Carriage> carriages, ServerPlayer streamer) {
        ChatPlantQueue queue = BY_STREAMER.get(streamer.getUUID());
        if (queue == null || queue.isEmpty()) return;
        Trains.Carriage here = PlayerMobBehindSpawner.groupContaining(carriages, streamer.getX(), streamer.getY(), streamer.getZ());
        if (here == null) return;
        UUID train = here.provider().getTrainId();
        int anchor = here.provider().getPIdx();
        double x = here.ship().worldToShip(new Vector3d(streamer.getX(), streamer.getY(), streamer.getZ())).x;
        if (queue.release(s -> s.passedBy(train, anchor, x) || isGone(level, carriages, s))) tellWaiting(streamer);

        List<Entry> waiting = queue.waiting();
        if (waiting.isEmpty()) return;
        int dir = direction(streamer);
        List<TrainTransformProvider> ahead = ahead(level, carriages, train, anchor, dir);
        if (ahead.isEmpty()) return;
        Map<TrainTransformProvider, Spots> spots = ahead.stream()
            .collect(Collectors.toMap(p -> p, p -> PlantSpots.scan(level, p, dir)));
        for (Entry entry : waiting.subList(0, Math.min(PER_SCAN, waiting.size()))) {
            Standing at = give(level, ahead, spots, entry, dir);
            if (at == null) continue;
            queue.planted(entry, at);
            LOGGER.info("[DungeonTrain] Live chat {} for {} goes to {} in group {}", entry.spawn(),
                streamer.getGameProfile().getName(), at.pos(), at.anchor());
        }
    }

    /** The way the streamer has travelled this life; forward before they have moved. */
    private static int direction(ServerPlayer streamer) {
        int travelled = streamer.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).travelledCarriageIndex();
        return travelled < 0 ? -1 : 1;
    }

    private static boolean isGone(ServerLevel level, List<Trains.Carriage> carriages, Standing s) {
        if (!Trains.knownAnchors(s.train()).contains(s.anchor())) return true;
        return carriages.stream().anyMatch(c -> c.provider().getPIdx() == s.anchor()
            && c.provider().getTrainId().equals(s.train()) && c.ship().isResident() && !s.alive() && level.getBlockState(s.pos()).isAir());
    }

    /** The finished groups ahead whose mobs have not come, nearest first, as many as hold {@link #CARRIAGES} carriages. */
    private static List<TrainTransformProvider> ahead(ServerLevel level, List<Trains.Carriage> carriages, UUID train, int anchor, int dir) {
        return carriages.stream()
            .filter(c -> c.ship().isResident() && c.provider().getTrainId().equals(train))
            .map(Trains.Carriage::provider)
            .filter(p -> dir * (p.getPIdx() - anchor) > 0 && p.isPlacedSuccessfully() && p.hasPendingContentsEntitySpawns()
                && !PendingContentsFill.isHeld(level, p.getPIdx()) && !PortalCarriageSelection.isPortalGroup(level, p.getPIdx()))
            .sorted(Comparator.comparingInt(p -> dir * p.getPIdx()))
            .limit(CARRIAGES)
            .toList();
    }

    /** Whether carriage {@code carriage} is one of the {@link #CARRIAGES} searched, {@code first} being the nearest. */
    static boolean inReach(int first, int carriage, int dir) {
        return dir * (carriage - first) < CARRIAGES;
    }

    @Nullable
    private static Standing give(ServerLevel level, List<TrainTransformProvider> ahead, Map<TrainTransformProvider, Spots> spots,
                                 Entry entry, int dir) {
        ChatSpawn spawn = entry.spawn();
        if (spawn.kind() == ChatSpawn.Kind.MOB) return bring(level, ahead.getFirst(), entry, dir);
        Block block = PlantBlocks.pick(spawn, level.random);
        List<BlockState> potted = List.of(PlantBlocks.potted(block));
        return switch (spawn.kind()) {
            case PLANT -> {
                Standing inSoil = plant(level, ahead, spots, Spots::soil, PlantBlocks.standing(block), entry, dir);
                yield inSoil != null ? inSoil : plant(level, ahead, spots, Spots::floor, potted, entry, dir);
            }
            case POTTED -> plant(level, ahead, spots, Spots::floor, potted, entry, dir);
            default -> plant(level, ahead, spots, Spots::floor, PlantBlocks.standing(block), entry, dir);
        };
    }

    /** An animal: it comes to one of the nearest group's carriages with that carriage's own mobs. */
    private static Standing bring(ServerLevel level, TrainTransformProvider group, Entry entry, int dir) {
        int slot = level.random.nextInt(group.getGroupSize());
        SentMobs.await(level, group.getTrainId(), group.getPIdx() + slot, entry.spawn().ids().getFirst(), entry.name());
        int pad = group.getGroupSize() > 1 ? CarriagePlacer.halfPadLen(group.dims()) : 0;
        BlockPos middle = group.getShipyardOrigin().offset(pad + slot * group.dims().length() + group.dims().length() / 2, 1, 0);
        return new Standing(group.getTrainId(), group.getPIdx(), dir, middle, true);
    }

    @Nullable
    private static Standing plant(ServerLevel level, List<TrainTransformProvider> ahead, Map<TrainTransformProvider, Spots> spots,
                                  Function<Spots, List<Spot>> where, List<BlockState> states, Entry entry, int dir) {
        TrainTransformProvider nearest = ahead.getFirst();
        int first = nearest.getPIdx() + (dir > 0 ? 0 : nearest.getGroupSize() - 1);
        for (TrainTransformProvider group : ahead) {
            for (Spot spot : where.apply(spots.get(group))) {
                if (!inReach(first, spot.carriage(), dir) || !place(level, spot.pos(), states)) continue;
                PlantTags.await(level, group.getTrainId(), group.getPIdx(), spot.pos(), states.getFirst().getBlock(), entry.name(), 0);
                return new Standing(group.getTrainId(), group.getPIdx(), dir, spot.pos(), false);
            }
        }
        return null;
    }

    /** Stand {@code states} on each other from {@code pos} up, all of them or none. */
    private static boolean place(ServerLevel level, BlockPos pos, List<BlockState> states) {
        for (int i = 0; i < states.size(); i++) {
            if (!level.getBlockState(pos.above(i)).isAir()) return false;
        }
        if (!states.getFirst().canSurvive(level, pos)) return false;
        return MobBreakContext.runPlacing(() -> {
            for (int i = 0; i < states.size(); i++) level.setBlock(pos.above(i), states.get(i), Block.UPDATE_ALL);
            return level.getBlockState(pos).is(states.getFirst().getBlock());
        });
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        BY_STREAMER.clear();
        LAST_SNOWMAN.clear();
    }
}
