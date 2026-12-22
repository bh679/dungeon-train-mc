package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.photo.album.TributePhotos;
import games.brennan.dungeontrain.portal.PortalStructure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;

/**
 * A pair that rolled the tribute room stands a player's saved room rather than the bare template:
 * a stranger's from the relay ({@link FoundTributeRooms}), or one drawn by {@link TributeRoomLottery} from this
 * server's store. With nothing saved yet the template itself stands, which is what every player's room starts as.
 */
public final class TributeRoomPlacement {

    private static final Logger LOGGER = LogUtils.getLogger();

    private TributeRoomPlacement() {}

    /**
     * A random saved player's room at {@code size} — the editor's test of the tribute room draws one
     * afresh each press — or the template as {@code player}'s own default when nobody has one.
     */
    public static Optional<TributeRoomBlob> randomSavedRoom(ServerLevel level, net.minecraft.server.level.ServerPlayer player,
                                                         games.brennan.dungeontrain.train.CarriageDims dims, Vec3i size) {
        String key = TributeRoomKeys.keyFor(level, player);
        List<String> owners = TributeRoomStore.owners(key);
        if (!owners.isEmpty()) {
            String owner = owners.get(level.random.nextInt(owners.size()));
            Optional<TributeRoomBlob> blob = TributeRoomStore.loadByOwner(owner, key);
            if (blob.isPresent() && blob.get().matches(size)) return blob.map(b -> shown(level, b));
        }
        return TributeRoomStore.defaultFor(level, player, dims).filter(b -> b.matches(size));
    }

    /** Over the hotbar, whose room this is: "This room is a tribute to and by <owner>". */
    public static void showBanner(net.minecraft.server.level.ServerPlayer player, TributeRoomBlob blob) {
        String name = blob.ownerName() == null || blob.ownerName().isBlank() ? "?" : blob.ownerName();
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("chat.dungeontrain.tribute_room.banner", name), true);
    }

    /** Tell {@code player} what the TV of the room at {@code roomOrigin} replays, when its owner has a last death. */
    public static void sendReport(ServerLevel level, net.minecraft.server.level.ServerPlayer player, BlockPos roomOrigin,
                                  Vec3i size, TributeRoomBlob blob) {
        if (!blob.hasReport()) return;
        net.minecraft.world.level.levelgen.structure.BoundingBox room = net.minecraft.world.level.levelgen.structure.BoundingBox.fromCorners(
            roomOrigin, roomOrigin.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1));
        TributeMainScreen.Screen screen = TributeMainScreen.find(level, room).orElse(null);
        if (screen == null) return;
        games.brennan.dungeontrain.net.DungeonTrainNet.sendTo(player, games.brennan.dungeontrain.net.TributeRoomReportPacket.of(
            screen.box(), screen.facing(), blob.ownerName(), blob.reportMessage(), blob.report()));
    }

    /** {@code planned} with a saved room attached when it is a home pair with a room to show; unchanged otherwise. */
    public static PortalStructure withPlayerRoom(ServerLevel level, PortalStructure planned, int pairKey) {
        if (!TributeRooms.TEMPLATE.equals(planned.roomName()) || planned.blob() != null) return planned;
        // Only rooms of this world's own difficulty, or Free Play rooms on a Free Play world.
        String key = TributeRoomKeys.keyFor(level, null);
        List<String> owners = TributeRoomStore.owners(key);
        Vec3i size = planned.roomSize();
        TributeRoomBlob stranger = strangersRoom(level, pairKey, key, size, owners.size());
        if (stranger != null) {
            LOGGER.info("[DungeonTrain] tribute room: pair {} stands {}'s room, found on the relay", pairKey, stranger.ownerName());
            return planned.withBlob(stranger.toPortalRoomBlob());
        }
        String owner = TributeRoomLottery.pick(level.getSeed(), pairKey, owners);
        if (owner == null) return planned;
        Optional<TributeRoomBlob> blob = TributeRoomStore.loadByOwner(owner, key);
        if (blob.isEmpty() || !blob.get().matches(size)) {
            LOGGER.info("[DungeonTrain] tribute room: pair {} drew {} but their room is missing or not {}x{}x{} — the template stands",
                pairKey, owner, size.getX(), size.getY(), size.getZ());
            return planned;
        }
        LOGGER.info("[DungeonTrain] tribute room: pair {} stands {}'s room (rev {})", pairKey, blob.get().ownerName(), blob.get().revision());
        return planned.withBlob(shown(level, blob.get()).toPortalRoomBlob());
    }

    /**
     * The stranger's room {@code pairKey} stands, or null for one of this server's own. Decided once: a pair keeps
     * its answer in this world, also when it wanted a stranger's room and none was waiting.
     */
    @org.jetbrains.annotations.Nullable
    private static TributeRoomBlob strangersRoom(ServerLevel level, int pairKey, String key, Vec3i size, int localRooms) {
        if (games.brennan.dungeontrain.portal.PortalTestSession.isTestStamp(pairKey)) return null;
        games.brennan.dungeontrain.world.DungeonTrainWorldData data = games.brennan.dungeontrain.world.DungeonTrainWorldData.get(level);
        if (data.tributeRoomPicks().containsKey(pairKey)) {
            TributeRoomBlob kept = FoundTributeRooms.standing(level, pairKey);
            // Still picked: this pair's answer stands. Let go of just now (Kid mode): it draws again below.
            if (data.tributeRoomPicks().containsKey(pairKey)) return kept != null && kept.matches(size) ? kept : null;
        }
        TributeRoomBlob drawn = TributeRoomLottery.isStranger(level.getSeed(), pairKey, localRooms)
            ? FoundTributeRooms.take(level, pairKey, key, size) : null;
        if (drawn == null) data.rememberTributeRoomPick(pairKey, games.brennan.dungeontrain.world.DungeonTrainWorldData.OWN_TRIBUTE_ROOM);
        return drawn;
    }

    /** {@code blob} with the pictures of its photos in this world. */
    private static TributeRoomBlob shown(ServerLevel level, TributeRoomBlob blob) {
        return blob.withSnapshot(TributePhotos.show(level.getServer(), blob.snapshot()));
    }
}
