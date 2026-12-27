package games.brennan.dungeontrain.train;

import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.train.CarriagePets.Fate;
import static games.brennan.dungeontrain.train.CarriagePets.fate;
import static games.brennan.dungeontrain.train.CarriagePets.mayUpload;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-logic tests for what happens to pets on a removed carriage. No Minecraft bootstrap. */
class CarriagePetsTest {

    @Test
    void sittingPetThatUploadedDriftsWithTheCarriage() {
        assertEquals(Fate.DRIFTS, fate(true, true));
        assertEquals(Fate.DRIFTS, fate(true, false));
    }

    @Test
    void anyOtherPetGoesToItsOnlineOwner() {
        // Standing, sitting in a carriage that does not drift, or a drift whose capture was deferred.
        assertEquals(Fate.SENT_HOME, fate(false, true));
    }

    @Test
    void petOfAnOfflineOwnerIsLeftInPlace() {
        assertEquals(Fate.LEFT, fate(false, false));
    }

    @Test
    void onlySittingPetsGoIntoAnUpload() {
        assertTrue(mayUpload(true, true), "a sitting pet stays in the build");
        assertFalse(mayUpload(true, false), "a standing pet belongs with its owner");
    }

    @Test
    void tamedHorsesStayPutLikeASittingPet() {
        assertTrue(CarriagePets.staysPut(true, false, false), "a tamed horse is never sent to its owner");
        assertFalse(CarriagePets.staysPut(false, false, false), "a wild horse is not a pet");
    }

    @Test
    void dogsStayOnlyWhenOrderedToSit() {
        assertTrue(CarriagePets.staysPut(true, true, true));
        assertFalse(CarriagePets.staysPut(true, true, false));
    }

    @Test
    void wildEntitiesAreUnaffected() {
        assertTrue(mayUpload(false, false));
        assertTrue(mayUpload(false, true));
    }

    private static final java.util.UUID DOG = new java.util.UUID(1, 1);

    private static net.minecraft.nbt.CompoundTag stored(Boolean sitting) {
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putUUID("UUID", DOG);
        if (sitting != null) tag.putBoolean("Sitting", sitting);
        return tag;
    }

    @Test
    void aStoredPetDriftsOnlyWhenAnUploadReallyHadIt() {
        assertTrue(CarriagePets.leftWithCarriage(stored(true), java.util.Set.of(DOG)));
        assertFalse(CarriagePets.leftWithCarriage(stored(true), java.util.Set.of()), "never confirmed: it goes to its owner");
        assertFalse(CarriagePets.leftWithCarriage(stored(false), java.util.Set.of(DOG)), "it has stood up since");
        assertTrue(CarriagePets.leftWithCarriage(stored(null), java.util.Set.of(DOG)), "a horse has no sit order");
    }
}
