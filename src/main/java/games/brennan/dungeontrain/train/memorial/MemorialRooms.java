package games.brennan.dungeontrain.train.memorial;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.discord.WorldInfoReporter;
import games.brennan.dungeontrain.event.DifficultyWorldLootEvents;
import games.brennan.dungeontrain.narrative.FlowerTributePool;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import games.brennan.dungeontrain.train.CarriageContentsRegistry;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriageGenerationConfig;
import games.brennan.dungeontrain.train.CarriagePlacer;
import games.brennan.dungeontrain.train.CarriageVariant;
import games.brennan.dungeontrain.train.ContentsFlip;
import games.brennan.dungeontrain.train.PendingContentsEntitySpawn;
import games.brennan.dungeontrain.train.TrainTransformProvider;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.train.chatplant.PlantTags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * The memorial rooms on the trains. A player who died in the Live chat, and everyone who planted a flower for them, is
 * owed one ({@link FlowerTributePool}): the next pen carriage to be built the way they are going gets the
 * {@code memorial} contents instead of its own. Stepping inside settles it. Turn round and get
 * {@link MemorialCourse#LEFT_BEHIND} carriages further away than they ever came, and it is owed again: another goes up
 * ahead of them, and the one they left gets a pen's ordinary contents.
 *
 * <p>Riders on one train share a room for the same death. All of it lives as long as the train does, which a restart
 * builds afresh, so nothing is saved: whoever has not reached theirs is still owed it. Server thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MemorialRooms {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The contents template. Weight 0 and opt-in, so no carriage ever draws it by itself. */
    public static final String CONTENTS_ID = "memorial";
    /** The only carriage that takes one. */
    static final String VARIANT_ID = "pen";

    private static final Map<GlobalPos, MemorialRoom> ROOMS = new HashMap<>();
    private static final Map<UUID, MemorialCourse> COURSES = new HashMap<>();

    /** The train a new carriage is being built on right now: only then may one be claimed. */
    @Nullable
    private static UUID building;

    private MemorialRooms() {}

    /** Run {@code contents}, a new carriage's contents pass on {@code train}, letting it become a memorial. */
    public static void whileBuilding(UUID train, Runnable contents) {
        building = train;
        try {
            contents.run();
        } finally {
            building = null;
        }
    }

    /** Whether the carriage at {@code origin} in its plot is a memorial. */
    public static boolean isAt(ServerLevel level, BlockPos origin) {
        return ROOMS.containsKey(GlobalPos.of(level.dimension(), origin));
    }

    /** Which way round the memorial in {@code carriage} stands: its lectern faces whoever it was put up for. */
    public static ContentsFlip.Flip flipAt(int carriage) {
        return ROOMS.values().stream().filter(r -> r.site().carriage() == carriage).findFirst()
            .map(MemorialRoom::flip).orElse(ContentsFlip.Flip.NONE);
    }

    /**
     * Make the carriage being built a memorial if a rider heading for it is owed one. Its shell must be standing and
     * its contents not yet. Whether it did.
     */
    public static boolean claim(ServerLevel level, BlockPos origin, CarriageVariant variant, CarriageDims dims,
                                CarriageGenerationConfig config, int carriage, int groupAnchorWorldX,
                                boolean withoutEnemies) {
        UUID train = building;
        if (train == null || !VARIANT_ID.equals(variant.id()) || !fits(dims)) return false;
        for (ServerPlayer player : level.players()) {
            if (!headedFor(player, train, carriage)) continue;
            FlowerTributePool.Book book = FlowerTributePool.waiting(player.getUUID()).stream()
                .filter(b -> !isPromised(player.getUUID(), b)).findFirst().orElse(null);
            if (book == null) continue;
            if (CarriageContentsRegistry.find(CONTENTS_ID).isEmpty()) return false;
            MemorialRoom.Site site = new MemorialRoom.Site(train, carriage, origin.immutable(), variant, dims, config,
                groupAnchorWorldX, withoutEnemies);
            ContentsFlip.Flip flip = new ContentsFlip.Flip(COURSES.get(player.getUUID()).dir() < 0, false, false);
            MemorialRoom room = new MemorialRoom(site, book, flip, MemorialRoomDresser.remember(level, site.floor()),
                everyoneFor(level, book, train, carriage), false, false);
            ROOMS.put(GlobalPos.of(level.dimension(), site.origin()), room);
            LOGGER.info("[DungeonTrain] Memorial for {} ({} flowers) goes in carriage {}, for {} and {} more",
                book.name(), book.flowers().size(), carriage, player.getGameProfile().getName(), room.owed().size() - 1);
            return true;
        }
        return false;
    }

    /**
     * Every rider heading for {@code carriage} who is owed this memorial and has none yet, and how far off they are.
     * Settled here because the rest of the carriages in the group are built before the next {@link #join}.
     */
    private static Map<UUID, Integer> everyoneFor(ServerLevel level, FlowerTributePool.Book book, UUID train, int carriage) {
        return level.players().stream()
            .filter(p -> headedFor(p, train, carriage) && !isPromised(p.getUUID(), book)
                && FlowerTributePool.waiting(p.getUUID()).stream().anyMatch(b -> b.latch().equals(book.latch())))
            .collect(Collectors.toMap(ServerPlayer::getUUID, p -> COURSES.get(p.getUUID()).distanceTo(carriage)));
    }

    /** Finish the memorial at {@code origin} once its template is in. A failure frees it, so it is owed again. */
    public static void dress(ServerLevel level, BlockPos origin) {
        GlobalPos key = GlobalPos.of(level.dimension(), origin);
        MemorialRoom room = ROOMS.get(key);
        if (room == null) return;
        try {
            MemorialRoomDresser.dress(level, room.site().floor(), room.flip(), room.book(), readerLocale(level, room),
                MemorialHeadstone.roll(room.book().id() * 31L + room.site().carriage()),
                (pos, plant, name, lift) -> PlantTags.await(level, room.site().train(), room.site().anchor(), pos, plant, name, lift));
        } catch (RuntimeException e) {
            ROOMS.remove(key);
            LOGGER.warn("[DungeonTrain] Memorial in carriage {} could not be finished", room.site().carriage(), e);
        }
    }

    private static String readerLocale(ServerLevel level, MemorialRoom room) {
        return room.owed().keySet().stream().map(level.getServer().getPlayerList()::getPlayer)
            .filter(java.util.Objects::nonNull).findFirst().map(WorldInfoReporter::clientLanguage).orElse("en_us");
    }

    private static boolean fits(CarriageDims dims) {
        return CarriageContentsPlacer.interiorSize(dims)
            .equals(new Vec3i(MemorialLayout.LENGTH, MemorialLayout.HEIGHT, MemorialLayout.WIDTH));
    }

    private static boolean headedFor(ServerPlayer player, UUID train, int carriage) {
        MemorialCourse course = COURSES.get(player.getUUID());
        return course != null && player.isAlive() && course.train().equals(train) && course.ahead(carriage);
    }

    private static boolean isPromised(UUID player, FlowerTributePool.Book book) {
        return ROOMS.values().stream().anyMatch(r -> r.isFor(book) && r.owed().containsKey(player));
    }

    /** Every boarding scan: follow the riders, then clear out the rooms nobody is coming to. */
    public static void tick(ServerLevel level, List<Trains.Carriage> carriages) {
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            Spot spot = locate(carriages, player);
            if (spot == null) continue;
            UUID train = spot.group().provider().getTrainId();
            MemorialCourse course = COURSES.merge(player.getUUID(), MemorialCourse.start(train, spot.carriage()),
                (was, start) -> was.seen(train, spot.carriage()));
            if (ROOMS.isEmpty()) continue;
            join(player, course);
            follow(level, player, spot, course);
        }
        if (!ROOMS.isEmpty()) sweep(level, carriages);
    }

    /** Someone else's memorial for the same death, still ahead of {@code player}, will do for them as well. */
    private static void join(ServerPlayer player, MemorialCourse course) {
        for (FlowerTributePool.Book book : FlowerTributePool.waiting(player.getUUID())) {
            if (isPromised(player.getUUID(), book)) continue;
            ROOMS.entrySet().stream()
                .filter(e -> !e.getValue().leaving() && e.getValue().isFor(book)
                    && e.getValue().site().train().equals(course.train()) && course.ahead(e.getValue().site().carriage()))
                .findFirst()
                .ifPresent(e -> e.setValue(e.getValue().awaiting(player.getUUID(), course.distanceTo(e.getValue().site().carriage()))));
        }
    }

    /** Settle the room {@code player} stands in, and give up the ones they have turned away from. */
    private static void follow(ServerLevel level, ServerPlayer player, Spot spot, MemorialCourse course) {
        UUID uuid = player.getUUID();
        replaceEach(level, room -> {
            if (!room.site().train().equals(course.train())) return room;
            if (!room.leaving() && spot.inside() && spot.carriage() == room.site().carriage() && isWaitingFor(uuid, room)) {
                FlowerTributePool.taken(uuid, room.book().id());
                LOGGER.info("[DungeonTrain] {} reached the memorial for {} in carriage {}",
                    player.getGameProfile().getName(), room.book().name(), room.site().carriage());
                return room.reachedBy(uuid);
            }
            Integer closest = room.owed().get(uuid);
            if (closest == null) return room;
            int distance = room.distanceTo(course.carriage());
            if (!MemorialCourse.leftBehind(closest, distance)) return room.awaiting(uuid, distance);
            LOGGER.info("[DungeonTrain] {} left the memorial for {} in carriage {} behind; it is owed again",
                player.getGameProfile().getName(), room.book().name(), room.site().carriage());
            return room.leftBy(uuid);
        });
    }

    private static boolean isWaitingFor(UUID player, MemorialRoom room) {
        return FlowerTributePool.waiting(player).stream().anyMatch(room::isFor);
    }

    private static void replaceEach(ServerLevel level, UnaryOperator<MemorialRoom> next) {
        ROOMS.replaceAll((key, room) -> key.dimension().equals(level.dimension()) ? next.apply(room) : room);
    }

    /** Forget rooms whose carriage is gone, and give the abandoned ones that are loaded their own contents back. */
    private static void sweep(ServerLevel level, List<Trains.Carriage> carriages) {
        for (Map.Entry<GlobalPos, MemorialRoom> e : List.copyOf(ROOMS.entrySet())) {
            if (!e.getKey().dimension().equals(level.dimension())) continue;
            MemorialRoom.Site site = e.getValue().site();
            if (!Trains.knownAnchors(site.train()).contains(site.anchor())) {
                ROOMS.remove(e.getKey());
                continue;
            }
            if (!e.getValue().leaving()) continue;
            Trains.Carriage group = loaded(carriages, site);
            if (group == null || isOccupied(level, carriages, site)) continue;
            ROOMS.remove(e.getKey());
            restore(level, group, e.getValue());
        }
    }

    @Nullable
    private static Trains.Carriage loaded(Collection<Trains.Carriage> carriages, MemorialRoom.Site site) {
        for (Trains.Carriage c : carriages) {
            TrainTransformProvider p = c.provider();
            if (p.getTrainId().equals(site.train()) && p.getPIdx() == site.anchor() && c.ship().isResident()
                && p.isPlacedSuccessfully()) return c;
        }
        return null;
    }

    private static boolean isOccupied(ServerLevel level, List<Trains.Carriage> carriages, MemorialRoom.Site site) {
        return level.players().stream().map(p -> locate(carriages, p))
            .anyMatch(s -> s != null && s.carriage() == site.carriage() && s.group().provider().getTrainId().equals(site.train()));
    }

    /** The room is out of {@link #ROOMS} by now, so the contents pass rolls what this carriage would always have had. */
    private static void restore(ServerLevel level, Trains.Carriage group, MemorialRoom room) {
        MemorialRoom.Site s = room.site();
        try {
            StructureTemplate before = room.before();
            MemorialRoomDresser.undress(level, s.floor(), before);
            CarriagePlacer.applyContentsBlocksAt(level, s.origin(), s.variant(), s.dims(), s.config(), s.carriage(),
                s.groupAnchorWorldX(), s.withoutEnemies());
            DifficultyWorldLootEvents.fingerprintCarriage(level, group.ship());
            // Its mobs come the way a new carriage's do, when someone is near. A group still waiting for its first
            // ones has this carriage among them already.
            if (!group.provider().hasPendingContentsEntitySpawns()) {
                group.provider().setPendingContentsEntitySpawns(new PendingContentsEntitySpawn[] {
                    new PendingContentsEntitySpawn(s.origin(), s.variant(), s.dims(), s.config(), s.carriage(),
                        s.groupAnchorWorldX(), s.withoutEnemies())});
            }
            LOGGER.info("[DungeonTrain] Memorial for {} taken out of carriage {}; it has a pen's own contents again",
                room.book().name(), s.carriage());
        } catch (RuntimeException e) {
            LOGGER.error("[DungeonTrain] Carriage {} could not be given its own contents back", s.carriage(), e);
        }
    }

    /** A rider's carriage, and whether they are within its walls rather than on its roof or beside it. */
    private record Spot(Trains.Carriage group, int carriage, boolean inside) {}

    /** How far off a group's box still counts as riding it: on the roof, or mid jump. */
    private static final double REACH = 3.0;

    @Nullable
    private static Spot locate(List<Trains.Carriage> carriages, ServerPlayer player) {
        for (Trains.Carriage c : carriages) {
            var box = c.ship().worldAABB();
            if (box == null || player.getX() < box.minX() - 1 || player.getX() > box.maxX() + 1
                || player.getY() < box.minY() - 1 || player.getY() > box.maxY() + REACH
                || player.getZ() < box.minZ() - 1 || player.getZ() > box.maxZ() + 1) continue;
            TrainTransformProvider p = c.provider();
            CarriageDims dims = p.dims();
            Vector3d at = c.ship().worldToShip(new Vector3d(player.getX(), player.getY(), player.getZ()));
            BlockPos origin = p.getShipyardOrigin();
            double along = at.x - origin.getX() - (p.getGroupSize() > 1 ? CarriagePlacer.halfPadLen(dims) : 0);
            int slot = Math.clamp((int) Math.floor(along / dims.length()), 0, p.getGroupSize() - 1);
            double x = along - slot * dims.length();
            double y = at.y - origin.getY();
            double z = at.z - origin.getZ();
            boolean inside = x >= 1 && x <= dims.length() - 1 && y > 0 && y < dims.height() - 1 && z >= 1 && z <= dims.width() - 1;
            return new Spot(c, p.getPIdx() + slot, inside);
        }
        return null;
    }

    /** One line per room, for the debug command. */
    public static List<String> describe() {
        return ROOMS.values().stream().map(r -> r.book().name() + ": " + r.book().flowers().size() + " flowers, carriage "
            + r.site().carriage() + (r.flip().x() ? " (facing back)" : "") + (r.reached() ? ", reached" : "")
            + (r.leaving() ? ", leaving" : "") + ", waiting for " + r.owed().size()).toList();
    }

    /** The middle of the floor just inside {@code player}'s next memorial, in the world; null when none is loaded. */
    @Nullable
    public static Vector3d doorOf(ServerLevel level, UUID player) {
        for (MemorialRoom r : ROOMS.values()) {
            if (!r.owed().containsKey(player)) continue;
            Trains.Carriage group = loaded(Trains.allCarriages(level), r.site());
            if (group == null) continue;
            BlockPos floor = r.site().floor();
            double x = r.flip().x() ? MemorialLayout.LENGTH - 0.5 : 0.5;
            return group.ship().shipToWorld(new Vector3d(floor.getX() + x, floor.getY() + 1, floor.getZ() + MemorialLayout.WIDTH / 2.0));
        }
        return null;
    }

    /** The trains are gone, and their rooms with them. */
    public static void clear() {
        ROOMS.clear();
        COURSES.clear();
    }

    /** Every train but {@code trainIds} is gone, and its rooms with it. */
    public static void retainTrains(Set<UUID> trainIds) {
        ROOMS.values().removeIf(room -> !trainIds.contains(room.site().train()));
        COURSES.values().removeIf(course -> !trainIds.contains(course.train()));
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) COURSES.remove(player.getUUID());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        COURSES.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        clear();
    }
}
