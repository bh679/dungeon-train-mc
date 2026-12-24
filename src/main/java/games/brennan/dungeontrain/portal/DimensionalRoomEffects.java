package games.brennan.dungeontrain.portal;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/**
 * The one server-side question every band effect asks before it touches an entity: <b>is it in a
 * dimensional carriage?</b> A dimensional carriage is somewhere else entirely, so nothing the band outside
 * does (End frost, wind, sphere gravity) reaches it.
 *
 * <p>Answered from {@link PortalTwinSpace#isInside}, the honest "below the bedrock, so in a room" test.
 * The train-side half of a room's corridor is not twin space; frost there is handled by
 * {@code EndFrostbite}, which counts the inside of a dimensional carriage as indoors.</p>
 */
public final class DimensionalRoomEffects {

    private DimensionalRoomEffects() {}

    /** True when {@code e} stands in twin space (a dimensional carriage's room or corridor) of the overworld. */
    public static boolean isExempt(ServerLevel level, Entity e) {
        if (level == null || e == null || level.dimension() != Level.OVERWORLD) return false;
        return PortalTwinSpace.isInside(level, e.getBlockX(), e.getY());
    }
}
