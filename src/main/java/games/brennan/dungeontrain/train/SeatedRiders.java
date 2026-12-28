package games.brennan.dungeontrain.train;

import net.minecraft.world.entity.Entity;

/**
 * Sits the riders of a vehicle that was just loaded from a save and placed, before it is added.
 *
 * <p>A saved rider keeps the position it had where it was saved, and moving its vehicle does not move
 * it. Added like that it usually stands in a chunk that is not ticking, where nothing ever brings it
 * to its seat: the vehicle arrives and its rider does not.</p>
 */
public final class SeatedRiders {

    private SeatedRiders() {}

    /** Put everyone riding {@code vehicle}, at every depth, in their seat. */
    public static void seat(Entity vehicle) {
        for (Entity rider : vehicle.getPassengers()) {
            vehicle.positionRider(rider);
            rider.setOldPosAndRot();
            seat(rider);
        }
    }
}
