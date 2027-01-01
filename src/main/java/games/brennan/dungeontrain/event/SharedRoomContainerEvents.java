package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.trainperks.builder.BonusBlocksChest;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
import games.brennan.dungeontrain.train.StorageContents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Storage changes inside a drifting dimensional room: the room twin of the container half of
 * {@link SharedCarriageAdvancementEvents}. Contents change no block state, so {@link SharedRoomEditEvents}
 * never sees them. A change is parked on the room ({@code SharedRoomRegistry.Instance#parkContainer}) on
 * close and on every player save, and {@link SharedRoomEvents} releases it with the save-then-upload order
 * of {@link SaveBeforeUpload}. Server-side only.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class SharedRoomContainerEvents {

    /** What a room container held the moment a player opened it, keyed by player. */
    private static final Map<UUID, OpenContainer> OPEN_CONTAINER = new ConcurrentHashMap<>();

    /**
     * A room container a player has open: which pair's room, where in it (a room-local offset, which
     * survives the room being re-stamped further down the line), and the signature the relay was last told of.
     */
    private record OpenContainer(int pairKey, BlockPos offset, long sentSig) {
        OpenContainer sent(long sig) {
            return new OpenContainer(pairKey, offset, sig);
        }
    }

    private SharedRoomContainerEvents() {}

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (SharedRoomRegistry.isEmpty()) return;
        BlockPos pos = event.getPos();
        SharedRoomRegistry.Instance inst = SharedRoomRegistry.byWorldPos(level, pos);
        if (inst == null || inst.isCulled()) return;
        // A Bonus Blocks chest never travels with the build.
        if (BonusBlocksChest.isBonusChest(level.getBlockEntity(pos))) return;
        StorageContents.Snapshot before = StorageContents.read(level, pos);
        if (before == null) return;
        OPEN_CONTAINER.put(player.getUUID(), new OpenContainer(inst.pairKey, inst.offsetOf(pos), before.sig()));
    }

    /** A player is being saved with a room container open: park what they moved so far. */
    @SubscribeEvent
    public static void onPlayerSave(PlayerEvent.SaveToFile event) {
        if (event.getEntity() instanceof ServerPlayer player) parkOpen(player);
    }

    @SubscribeEvent
    public static void onContainerClose(PlayerContainerEvent.Close event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        OpenContainer opened = OPEN_CONTAINER.remove(player.getUUID());
        if (opened != null) park(player, SharedRoomRegistry.byPair(opened.pairKey()), opened);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        // The menu closes only after this, with nothing left to compare it to.
        if (event.getEntity() instanceof ServerPlayer player) parkOpen(player);
        OPEN_CONTAINER.remove(event.getEntity().getUUID());
    }

    /** Park what {@code player} moved so far in the room container they have open, if any. */
    static void parkOpen(ServerPlayer player) {
        OpenContainer opened = OPEN_CONTAINER.get(player.getUUID());
        if (opened != null) parkOpen(player, opened, SharedRoomRegistry.byPair(opened.pairKey()));
    }

    /** {@link #parkOpen(ServerPlayer)} for a container in {@code inst}, which may already be out of the registry. */
    static void parkOpen(ServerPlayer player, SharedRoomRegistry.Instance inst) {
        OpenContainer opened = OPEN_CONTAINER.get(player.getUUID());
        if (opened != null && opened.pairKey() == inst.pairKey) parkOpen(player, opened, inst);
    }

    private static void parkOpen(ServerPlayer player, OpenContainer opened, SharedRoomRegistry.Instance inst) {
        Long sig = park(player, inst, opened);
        if (sig != null) OPEN_CONTAINER.put(player.getUUID(), opened.sent(sig));
    }

    /**
     * Park every cell of {@code opened} against its baseline if the contents moved off it.
     *
     * @return the live signature when something was parked, else null
     */
    private static Long park(ServerPlayer player, SharedRoomRegistry.Instance inst, OpenContainer opened) {
        if (inst == null || inst.isCulled()) return null;
        BlockPos pos = inst.roomOrigin().offset(opened.offset());
        StorageContents.Snapshot held = StorageContents.read(inst.level, pos);
        if (held == null || held.sig() == opened.sentSig()) return null;
        // Every half of a double chest shares the combined signature, so each is parked against the same baseline.
        for (BlockPos cell : StorageContents.cells(inst.level, pos)) {
            if (inst.contains(cell.getX(), cell.getY(), cell.getZ())) {
                inst.parkContainer(inst.offsetOf(cell), opened.sentSig());
            }
        }
        VisitEvents.noteParked(player, inst);
        return held.sig();
    }
}
