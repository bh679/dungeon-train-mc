package games.brennan.dungeontrain.hack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.provenance.ItemProvenance;
import games.brennan.dungeontrain.train.SharedCarriageRegistry;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
import games.brennan.dungeontrain.train.TrainCarriageAppender;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.train.id.CarriageIds;
import games.brennan.dungeontrain.util.WorldIds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Locale;
import java.util.Optional;

/**
 * Where a hack report or detection happened, and where its item came from, for the relay's review page.
 *
 * <p>{@link #context} is the holder's place at the time: the world (name, {@link WorldIds id}, dedicated server
 * or not), dimension, block position, the train carriage they are in, and the shared build they are in when it
 * drifts in from the relay. {@link #origin} is the item's own provenance record, as {@link ItemProvenance}
 * reads it. Both only read: nothing is written to the item, so its fingerprint and incident id stay the same.</p>
 *
 * <p>Never throws: a part that cannot be read is left out, and the report always goes.</p>
 */
public final class HackContext {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Longest world name sent; the relay keeps the same. */
    static final int MAX_WORLD_NAME = 64;

    private HackContext() {}

    /** The holder's place, or null when even the world cannot be read. */
    public static @Nullable JsonObject context(ServerPlayer player) {
        try {
            if (player == null) return null;
            MinecraftServer server = player.getServer();
            ServerLevel level = player.serverLevel();
            if (server == null || level == null) return null;
            BlockPos pos = player.blockPosition();
            Integer pIdx = carriageIndex(level, player);
            String carriage = pIdx == null ? null : carriageId(level, pIdx);
            Drift drift = drift(level, pos, pIdx);
            return contextJson(server.getWorldData().getLevelName(), WorldIds.of(server), server.isDedicatedServer(),
                level.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ(), carriage,
                drift == null ? null : drift.id(), drift == null ? null : drift.creator());
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] Hack report context could not be read: {}", t.toString());
            return null;
        }
    }

    /** The item's provenance record, or null for an item without one. */
    public static @Nullable JsonObject origin(ItemStack stack) {
        try {
            if (stack == null || stack.isEmpty()) return null;
            return ItemProvenance.view(stack).map(HackContext::originJson).orElse(null);
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] Hack report item origin could not be read: {}", t.toString());
            return null;
        }
    }

    /** A shared build's relay id and its creator's dashless uuid ("" when the lease carried none). */
    record Drift(int id, String creator) {}

    /**
     * The context body. {@code carriage}, {@code driftId} and {@code creator} are left out when null or blank;
     * the world name is clipped to {@link #MAX_WORLD_NAME}. Pure.
     */
    static JsonObject contextJson(String worldName, String worldId, boolean dedicated, String dim,
                                  int x, int y, int z, @Nullable String carriage,
                                  @Nullable Integer driftId, @Nullable String creator) {
        JsonObject ctx = new JsonObject();
        JsonObject world = new JsonObject();
        world.addProperty("name", HackReports.clip(worldName, MAX_WORLD_NAME));
        world.addProperty("id", worldId);
        world.addProperty("server", dedicated);
        ctx.add("world", world);
        ctx.addProperty("dim", dim);
        JsonArray pos = new JsonArray();
        pos.add(x);
        pos.add(y);
        pos.add(z);
        ctx.add("pos", pos);
        if (carriage != null && !carriage.isBlank()) ctx.addProperty("carriage", carriage);
        if (driftId != null) {
            JsonObject drift = new JsonObject();
            drift.addProperty("id", driftId);
            if (creator != null && !creator.isBlank()) drift.addProperty("creator", creator);
            ctx.add("drift", drift);
        }
        return ctx;
    }

    /** The origin body for a provenance view. {@code who} and {@code carriage} left out when empty. Pure. */
    static JsonObject originJson(ItemProvenance.View view) {
        JsonObject o = new JsonObject();
        o.addProperty("how", view.how().name().toLowerCase(Locale.ROOT));
        view.who().ifPresent(u -> o.addProperty("who", u.toString().replace("-", "")));
        o.addProperty("name", view.name() == null ? "" : view.name());
        o.addProperty("day", view.day());
        view.carriage().filter(c -> !c.isBlank()).ifPresent(c -> o.addProperty("carriage", c));
        o.addProperty("ain", view.ainCredited());
        return o;
    }

    private static @Nullable Integer carriageIndex(ServerLevel level, ServerPlayer player) {
        try {
            Trains.Carriage group = TrainCarriageAppender.groupAt(level, player);
            return group == null ? null : TrainCarriageAppender.carriageIndexAt(level, player, group.provider().dims());
        } catch (Throwable t) {
            return null;
        }
    }

    private static @Nullable String carriageId(ServerLevel level, int pIdx) {
        try {
            return CarriageIds.idFor(level, pIdx).id().format();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The drifting build the holder is in: a shared portal room around {@code pos}, else the one shared carriage
     * resident at {@code pIdx} in this level. Only one already on the relay (it has an id). Null otherwise.
     */
    private static @Nullable Drift drift(ServerLevel level, BlockPos pos, @Nullable Integer pIdx) {
        try {
            SharedRoomRegistry.Instance room = SharedRoomRegistry.byWorldPos(level, pos);
            if (room != null && room.relayId() != null) return new Drift(room.relayId(), room.authorUuid);
            if (pIdx == null) return null;
            Optional<SharedCarriageRegistry.Instance> only = Optional.empty();
            for (SharedCarriageRegistry.Instance c : SharedCarriageRegistry.all()) {
                if (c.level != level || c.pIdx != pIdx) continue;
                if (only.isPresent()) return null; // two trains share the index: can't tell which
                only = Optional.of(c);
            }
            return only.filter(c -> c.relayId() != null)
                .map(c -> new Drift(c.relayId(), c.authorUuid)).orElse(null);
        } catch (Throwable t) {
            return null;
        }
    }
}
