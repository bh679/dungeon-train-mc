package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.compat.photo.FoundRoomPhotos;
import games.brennan.dungeontrain.event.SharedCarriageGate;
import games.brennan.dungeontrain.net.relay.TributeRoomClient;
import games.brennan.dungeontrain.portal.PortalRoomMemory;
import games.brennan.dungeontrain.train.CarriageBlockSnapshot;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Other players' tribute rooms, from the relay: drawn ahead of need, and kept by the world that stands one.
 *
 * <p>The relay sends only emptied, screened copies, and {@link FoundRoomLock} takes the same things out again here. A
 * couple are fetched in the background and wait; a pair that rolls a stranger's room takes one ({@link #take}) or, with
 * none waiting (offline, or a world just begun), stands a room of this computer's as it always did.</p>
 *
 * <p><b>The same room every time.</b> A pair's pick is remembered in the world and its room written into the world's
 * folder, so a restart or a change by its owner never swaps it. A room taken down since ({@link TributeRoomClient#gone},
 * asked as the world starts) is let go, and its pair draws again. Only pairs that already have a pick wait for that, and
 * only for {@link #CHECK_SECONDS}: they are stood a little later, and nothing blocks.</p>
 *
 * <p>Fetching, reading and writing are off the server thread. Everything else is on it.</p>
 */
public final class FoundTributeRooms {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String DIR = "dungeontrain/found-tribute-rooms";
    private static final long CHECK_SECONDS = 6;
    /** Rooms waiting for a pair to roll one. */
    private static final int WAITING = 2;
    private static final int TICK_EVERY = 100;
    private static final long RETRY_MS = 60_000L;
    /** The relay had nobody new: strangers' rooms change slowly. */
    private static final long EMPTY_RETRY_MS = 10 * 60_000L;
    /** The relay's cap on owners left out of one draw. */
    private static final int MAX_EXCLUDE = 128;
    private static final String NAME = "[A-Za-z0-9_]{1,16}";
    private static final String OWNER = "[0-9a-f]{32}";

    /**
     * One stranger's room, ready to stand. {@code photos}: the pictures it may show, by hash. {@code kidSafe}: drawn
     * from the relay's kid-safe rooms, so a world in Kid mode may show it.
     */
    record Found(int id, TributeRoomBlob blob, Map<String, String> photos, boolean kidSafe) {}

    private static final List<Found> waiting = new ArrayList<>();
    /** The rooms this world's pairs have picked, by relay id. */
    private static final Map<Integer, Found> kept = new ConcurrentHashMap<>();
    private static volatile boolean ready = true;
    private static boolean asking;
    private static long nextAskMs;
    /** Told apart by this, so an answer for the last world never lands in this one. */
    private static int world;

    private FoundTributeRooms() {}

    // ---- the world starts and stops ----------------------------------------------

    /** Read the rooms this world's pairs already picked, and let go of any taken down since. */
    public static void onServerStarted(MinecraftServer server) {
        reset();
        ServerLevel level = server.overworld();
        Map<Integer, Integer> picks = DungeonTrainWorldData.get(level).tributeRoomPicks();
        Set<Integer> ids = new TreeSet<>(picks.values());
        ids.remove(DungeonTrainWorldData.OWN_TRIBUTE_ROOM);
        if (ids.isEmpty()) return;
        ready = false;
        int here = world;
        Path dir = directory(server);
        var files = TributeRoomStore.supplyIo(() -> readAll(dir, ids));
        var gone = TributeRoomClient.gone(ids).completeOnTimeout(null, CHECK_SECONDS, TimeUnit.SECONDS).exceptionally(e -> null);
        files.thenCombine(gone, (rooms, down) -> {
            server.execute(() -> {
                if (here == world) settle(level, rooms, down == null ? Set.of() : down);
            });
            return true;
        }).exceptionally(e -> {
            LOGGER.warn("[DungeonTrain] tribute room: this world's found rooms not read: {}", e.toString());
            if (here == world) ready = true;
            return false;
        });
    }

    private static void settle(ServerLevel level, Map<Integer, Found> rooms, Set<Integer> down) {
        DungeonTrainWorldData data = DungeonTrainWorldData.get(level);
        for (Map.Entry<Integer, Integer> pick : Map.copyOf(data.tributeRoomPicks()).entrySet()) {
            int id = pick.getValue();
            if (id == DungeonTrainWorldData.OWN_TRIBUTE_ROOM || (rooms.containsKey(id) && !down.contains(id))) continue;
            // Its blocks as a visitor left them are the same room, so that memory goes too.
            data.forgetTributeRoomPick(pick.getKey());
            PortalRoomMemory.forget(level, pick.getKey());
            TributeRoomStore.runIo(() -> delete(directory(level.getServer()), id));
            LOGGER.info("[DungeonTrain] tribute room: pair {} lets go of found room {} ({})", pick.getKey(), id,
                down.contains(id) ? "taken down" : "its file is gone");
        }
        rooms.forEach((id, room) -> {
            if (!down.contains(id)) kept.put(id, room);
        });
        ready = true;
    }

    public static void reset() {
        world++;
        waiting.clear();
        kept.clear();
        asking = false;
        nextAskMs = 0;
        ready = true;
    }

    /** False only for the first moments of a world that already stands strangers' rooms: its tribute rooms wait for them. */
    public static boolean ready() {
        return ready;
    }

    // ---- fetching ahead ----------------------------------------------------------

    /** Keep a couple of rooms of this world's own kind waiting. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % TICK_EVERY != 0 || asking || !ready) return;
        ServerLevel level = server.overworld();
        if (level.players().isEmpty() || !PerksGate.isOn() || !SharedCarriageGate.canLease()) return;
        String key = TributeRoomKeys.keyFor(level, null);
        if (PerksGate.TEST_PROFILE.equals(key)) return;
        // Free Play or Kid mode switched on mid-run: the rooms waiting may be of the other kind.
        boolean kid = SharedCarriageGate.leasesKidSafeOnly();
        waiting.removeIf(room -> !key.equals(room.blob().difficulty()) || !shows(room.kidSafe(), kid));
        if (waiting.size() >= WAITING || System.currentTimeMillis() < nextAskMs) return;
        ask(server, level, key);
    }

    private static void ask(MinecraftServer server, ServerLevel level, String key) {
        asking = true;
        int here = world;
        RegistryAccess registries = server.registryAccess();
        Vec3i size = TributeRooms.size(level, DungeonTrainWorldData.get(level).dims());
        List<String> met = met(level);
        boolean kid = SharedCarriageGate.leasesKidSafeOnly();
        TributeRoomStore.supplyIo(() -> exclude(met, TributeRoomStore.owners(key)))
            .thenCompose(skip -> TributeRoomClient.draw(key, size, WAITING, kid, skip))
            .thenApply(drawn -> drawn == null ? null : drawn.stream().flatMap(d -> open(d, key, size, registries, kid).stream()).toList())
            .exceptionally(e -> {
                LOGGER.warn("[DungeonTrain] tribute room: strangers' rooms not drawn: {}", e.toString());
                return null;
            })
            .thenAccept(rooms -> server.execute(() -> {
                if (here != world) return;
                asking = false;
                nextAskMs = rooms == null ? System.currentTimeMillis() + RETRY_MS
                    : rooms.isEmpty() ? System.currentTimeMillis() + EMPTY_RETRY_MS : 0;
                if (rooms == null) return;
                rooms.stream().filter(r -> waiting.size() < WAITING && waiting.stream().noneMatch(w -> w.id() == r.id()))
                    .forEach(waiting::add);
                LOGGER.info("[DungeonTrain] tribute room: {} stranger's room(s) waiting ({})", waiting.size(), key);
            }));
    }

    /** Whoever this world has met already: the players in it, and the owners of the rooms waiting or picked. */
    private static List<String> met(ServerLevel level) {
        List<String> out = new ArrayList<>();
        level.players().forEach(p -> out.add(TributeRoomStore.dashless(p.getUUID())));
        waiting.forEach(r -> out.add(r.blob().owner()));
        kept.values().forEach(r -> out.add(r.blob().owner()));
        return out;
    }

    static List<String> exclude(List<String> met, List<String> local) {
        return Stream.concat(met.stream(), local.stream()).distinct().limit(MAX_EXCLUDE).toList();
    }

    /** Whether a room may stand in a world: Kid mode shows only rooms drawn kid-safe. Pure. */
    static boolean shows(boolean roomKidSafe, boolean kidMode) {
        return roomKidSafe || !kidMode;
    }

    static Optional<Found> open(TributeRoomClient.Drawn drawn, String key, Vec3i size, RegistryAccess registries) {
        return open(drawn, key, size, registries, false);
    }

    /** A drawn room opened, emptied again and checked; empty when anything about it is off. */
    static Optional<Found> open(TributeRoomClient.Drawn drawn, String key, Vec3i size, RegistryAccess registries, boolean kidSafe) {
        try {
            if (!key.equals(drawn.key()) || !drawn.owner().matches(OWNER) || !drawn.name().matches(NAME) || drawn.id() <= 0) {
                return Optional.empty();
            }
            CompoundTag tag = CarriageBlockSnapshot.decode(drawn.blob());
            CompoundTag snap = TributeRoomLegacy.migrate(FoundRoomLock.lock(tag.getCompound("snap"), drawn.photos().keySet()));
            TributeRoomBlob blob = new TributeRoomBlob(drawn.owner(), drawn.name(), snap, 1, 0L, key);
            if (!blob.matches(size)) return Optional.empty();
            return Optional.of(new Found(drawn.id(), withRecap(blob, tag.getCompound("recap"), registries), drawn.photos(), kidSafe));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] tribute room: found room {} doesn't open: {}", drawn.id(), e.toString());
            return Optional.empty();
        }
    }

    /** {@code blob} with its owner's last death for the TV, in the form this install's own reports have. */
    private static TributeRoomBlob withRecap(TributeRoomBlob blob, CompoundTag recap, RegistryAccess registries) {
        if (!recap.contains(TributeRecap.STATS)) return blob;
        recap.put(TributeRecap.GEAR, FoundRoomLock.lockGear(recap.getCompound(TributeRecap.GEAR)));
        try {
            return blob.withReport(LastDeathReports.encode(TributeRecap.decode(recap, registries), registries),
                recap.getString(TributeRecap.MESSAGE), 0L);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] tribute room: {}'s last death left out: {}", blob.ownerName(), e.toString());
            return blob;
        }
    }

    // ---- standing one --------------------------------------------------------------

    /** A stranger's room for {@code pairKey}, from now on this pair's in this world; null with none waiting. */
    @Nullable
    static TributeRoomBlob take(ServerLevel level, int pairKey, String key, Vec3i size) {
        Found room = waiting.stream().filter(r -> key.equals(r.blob().difficulty()) && r.blob().matches(size)).findFirst().orElse(null);
        if (room == null) return null;
        waiting.remove(room);
        kept.put(room.id(), room);
        DungeonTrainWorldData.get(level).rememberTributeRoomPick(pairKey, room.id());
        Path dir = directory(level.getServer());
        TributeRoomStore.runIo(() -> write(dir, room));
        return show(level, room);
    }

    /**
     * The stranger's room {@code pairKey} picked in this world, or null. A pick Kid mode may not show (switched on
     * since it was drawn) is let go, as one taken down is: the pair draws again.
     */
    @Nullable
    static TributeRoomBlob standing(ServerLevel level, int pairKey) {
        Found room = roomOf(level, pairKey);
        if (room == null) return null;
        if (!shows(room.kidSafe(), SharedCarriageGate.leasesKidSafeOnly())) {
            letGo(level, pairKey, room.id());
            LOGGER.info("[DungeonTrain] tribute room: pair {} lets go of found room {} (Kid mode)", pairKey, room.id());
            return null;
        }
        return show(level, room);
    }

    /** {@code pairKey} forgets the room it picked, and what visitors left in it; its file goes once no pair keeps it. */
    private static void letGo(ServerLevel level, int pairKey, int id) {
        DungeonTrainWorldData data = DungeonTrainWorldData.get(level);
        data.forgetTributeRoomPick(pairKey);
        PortalRoomMemory.forget(level, pairKey);
        if (data.tributeRoomPicks().containsValue(id)) return;
        kept.remove(id);
        TributeRoomStore.runIo(() -> delete(directory(level.getServer()), id));
    }

    /** As {@link #standing}, only read: nothing is sent for. */
    @Nullable
    public static TributeRoomBlob of(ServerLevel level, int pairKey) {
        Found room = roomOf(level, pairKey);
        return room == null ? null : room.blob();
    }

    @Nullable
    private static Found roomOf(ServerLevel level, int pairKey) {
        if (kept.isEmpty()) return null;
        Integer id = DungeonTrainWorldData.get(level).tributeRoomPicks().get(pairKey);
        return id == null ? null : kept.get(id);
    }

    private static TributeRoomBlob show(ServerLevel level, Found room) {
        FoundRoomPhotos.fetch(level.getServer(), room.photos());
        return room.blob();
    }

    // ---- the world's own copies (IO thread) ------------------------------------------

    private static Path directory(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve(DIR);
    }

    static void write(Path dir, Found room) {
        CompoundTag tag = room.blob().encode();
        CompoundTag photos = new CompoundTag();
        room.photos().forEach(photos::putString);
        tag.put("photos", photos);
        tag.putBoolean("kidSafe", room.kidSafe());
        Path file = dir.resolve(room.id() + ".nbt");
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve(room.id() + ".tmp");
            NbtIo.writeCompressed(tag, tmp);
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] tribute room: found room {} not kept in this world: {}", room.id(), e.toString());
        }
    }

    private static void delete(Path dir, int id) {
        try {
            Files.deleteIfExists(dir.resolve(id + ".nbt"));
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] tribute room: found room {} let go of but its file stays: {}", id, e.toString());
        }
    }

    static Map<Integer, Found> readAll(Path dir, Set<Integer> ids) {
        Map<Integer, Found> out = new HashMap<>();
        for (int id : ids) {
            Path file = dir.resolve(id + ".nbt");
            if (!Files.isRegularFile(file)) continue;
            try {
                CompoundTag tag = NbtIo.readCompressed(file, NbtAccounter.create(games.brennan.dungeontrain.train.RelayBlobLimits.MAX_ACCOUNTED_BYTES));
                TributeRoomBlob blob = TributeRoomBlob.decode(tag);
                if (blob == null) continue;
                Map<String, String> photos = new HashMap<>();
                CompoundTag saved = tag.getCompound("photos");
                saved.getAllKeys().forEach(hash -> photos.put(hash, saved.getString(hash)));
                // Rooms kept before this was written down count as not kid-safe.
                out.put(id, new Found(id, blob, Map.copyOf(photos), tag.getBoolean("kidSafe")));
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("[DungeonTrain] tribute room: found room {} in this world doesn't read: {}", id, e.toString());
            }
        }
        return out;
    }
}
