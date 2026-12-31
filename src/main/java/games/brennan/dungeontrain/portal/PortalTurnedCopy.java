package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Block;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * Another world's room, turned half a circle and ready to stand in this one in place of a pair's own.
 *
 * <p>The other world walks in at one end; this world walks in at the other. So what is handed over
 * is turned ({@link PortalRoomTurn}), and the doors swap: this world's entry door is the other
 * world's exit door seen from the far side, and the same the other way. A door's height is kept; its
 * place across the room is mirrored, which {@link #turnedDoorOffset} works out.</p>
 *
 * @param roomName the room's name, the same in both worlds
 * @param settings the room's settings as this world stands it: the other world's, doors swapped and
 *                 mirrored
 * @param snapshot the room's blocks, block entities and entities, already turned
 * @param hostId   dashless uuid of the player whose world the room is from, "" when not known
 */
public record PortalTurnedCopy(String roomName, PortalRoomSettings settings, CompoundTag snapshot, String hostId) {

    public PortalTurnedCopy {
        Objects.requireNonNull(roomName, "roomName");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(snapshot, "snapshot");
        if (hostId == null) hostId = "";
    }

    /** The room's box, shell included. */
    public Vec3i size() {
        return new Vec3i(snapshot.getInt("l"), snapshot.getInt("h"), snapshot.getInt("w"));
    }

    /** The blob the pair stamps: the turned room, marked as out of another world when the host is known. */
    public PortalRoomBlob blob() {
        return PortalRoomBlob.live(snapshot, hostId);
    }

    /**
     * The copy of a room another world captured, or null when its doors cannot be met here.
     *
     * @param hostSettings the settings the other world's pair stands the room with (its structure's,
     *                     so a generated room's fitted doors and enclosure are in them)
     * @param hostSnapshot the room box as the other world captured it, not turned
     * @param dims         this world's carriage size, which must be the other world's too
     */
    public static PortalTurnedCopy of(String roomName, PortalRoomSettings hostSettings, CompoundTag hostSnapshot,
                                      String hostId, CarriageDims dims, HolderGetter<Block> blocks) {
        Vec3i size = new Vec3i(hostSnapshot.getInt("l"), hostSnapshot.getInt("h"), hostSnapshot.getInt("w"));
        PortalRoomSettings turned = turnedSettings(hostSettings, dims, size);
        if (turned == null) return null;
        return new PortalTurnedCopy(roomName, turned, PortalRoomTurn.turn(hostSnapshot, blocks), hostId);
    }

    /**
     * {@code host}'s settings as the world at the other end stands the same room, or null when a
     * door cannot be placed there.
     *
     * <p>Entry and exit swap. Each door's height comes across as it is, read through the same clamp
     * the stamp uses, so what is carried is where the door really stands and not what was typed.</p>
     */
    public static PortalRoomSettings turnedSettings(PortalRoomSettings host, CarriageDims dims, Vec3i size) {
        int width = size.getZ();
        int height = size.getY();
        OptionalInt entry = turnedDoorOffset(dims, width, host.exitDoorOffset().value());
        OptionalInt exit = turnedDoorOffset(dims, width, host.doorOffset().value());
        if (entry.isEmpty() || exit.isEmpty()) return null;
        int entryHeight = PortalRoomLayout.clampDoorHeightOffset(dims, height, host.exitDoorHeightOffset().value());
        int exitHeight = PortalRoomLayout.clampDoorHeightOffset(dims, height, host.doorHeightOffset().value());
        return host
            .withDoorOffset(new PortalRoomDoorOffset(entry.getAsInt()))
            .withExitDoorOffset(new PortalRoomDoorOffset(exit.getAsInt()))
            .withDoorHeightOffset(new PortalRoomDoorHeightOffset(entryHeight))
            .withExitDoorHeightOffset(new PortalRoomDoorHeightOffset(exitHeight));
    }

    /**
     * The door offset that puts a hallway's mouth on a door the other world stands at
     * {@code hostOffset}, once the room is turned; empty when the room has no slack for it.
     *
     * <p>A hallway is the carriage's width across and meets the room over that whole width, so it is
     * the mouth that has to land on the turned mouth, not just its walkway line. Turning swaps the
     * room's two sides, which is {@code -c} when the room's width and the carriage's are both odd or
     * both even. When they differ the room has an odd number of spare cells and no door can sit dead
     * centre: the mirror image is then one cell further on, {@code -c - 1} for an even room on an odd
     * carriage and {@code -c + 1} for an odd room on an even one. Both worlds read
     * {@code hostOffset} through {@link PortalRoomLayout#clampDoorOffset}, as the stamp does.</p>
     */
    public static OptionalInt turnedDoorOffset(CarriageDims dims, int width, int hostOffset) {
        int stood = PortalRoomLayout.clampDoorOffset(dims, width, hostOffset);
        int wanted = -stood - (width % 2 == 0 ? 1 : 0) + (dims.width() % 2 == 0 ? 1 : 0);
        return PortalRoomLayout.clampDoorOffset(dims, width, wanted) == wanted
            ? OptionalInt.of(wanted) : OptionalInt.empty();
    }
}
