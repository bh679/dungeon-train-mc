package games.brennan.dungeontrain.portal;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.Set;

/**
 * The entity half of {@link PortalRoomTurn}: a snapshot's {@code ents} list turned half a circle.
 *
 * <p>An entry is {@code { id, p:[dx,dy,dz], y:<yaw>, bb, dn?, n:<entity data> } }
 * ({@code CarriageEntitySnapshot}). Its place and its yaw turn, and so does what its own data says
 * about which way it faces, by the rules vanilla applies to a live entity as a structure is placed
 * ({@code Entity.rotate}, {@code HangingEntity.rotate}):</p>
 * <ul>
 *   <li>{@code Rotation}'s yaw, on the entity and on everything riding it, so a boat's riders
 *       still face the way the boat does;</li>
 *   <li>an item frame's {@code Facing} and a painting's {@code facing}, so each hangs on the wall
 *       that is now behind it; a frame on a floor or ceiling keeps its face and has what it shows
 *       turned instead;</li>
 *   <li>a shulker's {@code AttachFace}.</li>
 * </ul>
 *
 * <p>An armour stand's pose is relative to its body, so its yaw is all that turns. What an entity
 * saves as world coordinates (a hanging entity's {@code TileX/Y/Z}, a bed, a hive) is not read from
 * a snapshot at all: the stamp works those out again from where the entity lands.</p>
 */
final class PortalRoomTurnEntities {

    private static final Set<String> ITEM_FRAMES = Set.of("minecraft:item_frame", "minecraft:glow_item_frame");
    private static final String PAINTING = "minecraft:painting";
    private static final String SHULKER = "minecraft:shulker";
    private static final String MAP = "minecraft:filled_map";

    private PortalRoomTurnEntities() {}

    /** {@code ents} turned about the box {@code turn} describes, as a new list. */
    static ListTag turn(ListTag ents, PortalLiveTurn turn) {
        ListTag out = new ListTag();
        for (int i = 0; i < ents.size(); i++) out.add(turnEntry(ents.getCompound(i), turn));
        return out;
    }

    private static CompoundTag turnEntry(CompoundTag entry, PortalLiveTurn turn) {
        CompoundTag out = entry.copy();
        ListTag p = entry.getList("p", Tag.TAG_DOUBLE);
        if (p.size() == 3) {
            PortalLiveTurn.Point to = turn.turn(p.getDouble(0), p.getDouble(1), p.getDouble(2));
            ListTag moved = new ListTag();
            moved.add(DoubleTag.valueOf(to.x()));
            moved.add(DoubleTag.valueOf(to.y()));
            moved.add(DoubleTag.valueOf(to.z()));
            out.put("p", moved);
        }
        if (entry.contains("y", Tag.TAG_ANY_NUMERIC)) {
            out.putFloat("y", PortalLiveTurn.turnYaw(entry.getFloat("y")));
        }
        if (entry.contains("n", Tag.TAG_COMPOUND)) {
            out.put("n", turnData(entry.getCompound("n")));
        }
        return out;
    }

    /** One entity's saved data, and that of everything riding it, turned. */
    static CompoundTag turnData(CompoundTag data) {
        CompoundTag out = data.copy();
        ListTag rotation = data.getList("Rotation", Tag.TAG_FLOAT);
        if (rotation.size() == 2) {
            ListTag turned = new ListTag();
            turned.add(FloatTag.valueOf(PortalLiveTurn.turnYaw(rotation.getFloat(0))));
            turned.add(FloatTag.valueOf(rotation.getFloat(1)));
            out.put("Rotation", turned);
        }
        String id = data.getString("id");
        if (ITEM_FRAMES.contains(id) && data.contains("Facing", Tag.TAG_ANY_NUMERIC)) {
            int facing = data.getByte("Facing");
            if (Direction.from3DDataValue(facing).getAxis().isVertical()) {
                out.putByte("ItemRotation", (byte) turnShown(data.getByte("ItemRotation"), shows(data, MAP)));
            } else {
                out.putByte("Facing", (byte) PortalRoomTurn.turnDirection3d(facing));
            }
        } else if (PAINTING.equals(id) && data.contains("facing", Tag.TAG_ANY_NUMERIC)) {
            // Direction.get2DDataValue: four values a quarter turn apart.
            out.putByte("facing", (byte) Math.floorMod(data.getByte("facing") + 2, 4));
        } else if (SHULKER.equals(id) && data.contains("AttachFace", Tag.TAG_ANY_NUMERIC)) {
            out.putByte("AttachFace", (byte) PortalRoomTurn.turnDirection3d(data.getByte("AttachFace")));
        }
        if (data.contains("Passengers", Tag.TAG_LIST)) {
            ListTag riders = data.getList("Passengers", Tag.TAG_COMPOUND);
            ListTag turned = new ListTag();
            for (int i = 0; i < riders.size(); i++) turned.add(turnData(riders.getCompound(i)));
            out.put("Passengers", turned);
        }
        return out;
    }

    private static boolean shows(CompoundTag frame, String itemId) {
        return itemId.equals(frame.getCompound("Item").getString("id"));
    }

    /**
     * What a frame lying flat shows, turned half a circle. A frame counts eight steps to a full
     * circle for an item and four for a map (which reads the count modulo four), so half a circle is
     * four steps or two; the map's unread high step is kept, so turning twice gives the count back.
     */
    static int turnShown(int itemRotation, boolean map) {
        int steps = Math.floorMod(itemRotation, 8);
        return map ? (steps & 4) | ((steps + 2) & 3) : (steps + 4) & 7;
    }
}
