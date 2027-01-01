package games.brennan.dungeontrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The decor fingerprint — the value that decides whether a shared carriage's entities have been EDITED
 * (an armor stand placed, a painting moved) as opposed to simply having wandered. Getting this wrong is
 * expensive in both directions: too sensitive and every sweep re-uploads the build, too blunt and a
 * builder's item frame never reaches the pool at all.
 *
 * <p>Capture and spawn themselves need a live server level and a Sable sub-level, so they are exercised
 * in-game rather than here; these are the pure parts.</p>
 */
class CarriageEntitySnapshotTest {

    private static CompoundTag ent(String id, double x, double y, double z, String name) {
        CompoundTag e = new CompoundTag();
        e.putString("id", id);
        ListTag p = new ListTag();
        p.add(DoubleTag.valueOf(x));
        p.add(DoubleTag.valueOf(y));
        p.add(DoubleTag.valueOf(z));
        e.put("p", p);
        if (name != null) e.putString("dn", name);
        return e;
    }

    private static ListTag ents(CompoundTag... entries) {
        ListTag list = new ListTag();
        for (CompoundTag e : entries) list.add(e);
        return list;
    }

    @Test
    void aRiderLosesItsSavedIdentityHoweverDeepItSits() {
        CompoundTag chicken = identified();
        CompoundTag donkey = identified();
        donkey.put("Passengers", ents(chicken));
        CompoundTag cart = identified();
        cart.put("Passengers", ents(donkey));

        CarriageEntitySnapshot.stripIds(cart);

        CompoundTag seated = cart.getList("Passengers", Tag.TAG_COMPOUND).getCompound(0);
        CompoundTag onTop = seated.getList("Passengers", Tag.TAG_COMPOUND).getCompound(0);
        assertFalse(cart.hasUUID("UUID"));
        assertFalse(seated.hasUUID("UUID"), "two copies of one rider cannot share a world");
        assertFalse(onTop.hasUUID("UUID"));
    }

    private static CompoundTag identified() {
        CompoundTag nbt = new CompoundTag();
        nbt.putUUID("UUID", java.util.UUID.randomUUID());
        return nbt;
    }

    @Test
    void parkingAMinecartChangesTheFingerprintAndAWanderingMobOrBoatDoesNot() {
        ListTag before = ents(ent("minecraft:item_frame", 3.5, 2.5, 0.06, null));
        ListTag minecart = ents(
            ent("minecraft:item_frame", 3.5, 2.5, 0.06, null),
            ent("minecraft:chest_minecart", 1.5, 0, 4.5, null));
        ListTag villager = ents(
            ent("minecraft:item_frame", 3.5, 2.5, 0.06, null),
            ent("minecraft:villager", 1.5, 0, 4.5, null));
        ListTag boat = ents(
            ent("minecraft:item_frame", 3.5, 2.5, 0.06, null),
            ent("minecraft:boat", 1.5, 0, 4.5, null));

        assertNotEquals(CarriageEntitySnapshot.decorFingerprint(before),
            CarriageEntitySnapshot.decorFingerprint(minecart), "a minecart is an authoring decision");
        assertEquals(CarriageEntitySnapshot.decorFingerprint(before),
            CarriageEntitySnapshot.decorFingerprint(villager), "a villager is its own business");
        assertEquals(CarriageEntitySnapshot.decorFingerprint(before),
            CarriageEntitySnapshot.decorFingerprint(boat), "a boat is never saved, so it is not an edit");
    }

    @Test
    void aResizeKeepsWhatStandsInsideTheNewBox() {
        ListTag ents = ents(
            ent("minecraft:villager", 1.5, 1, 1.5, null),
            ent("minecraft:armor_stand", 11.5, 1, 1.5, null),
            ent("minecraft:item_frame", 1.5, 8.5, 1.0, null));
        ListTag before = ents.copy();

        assertEquals(List.of("minecraft:villager"),
            CarriageEntitySnapshot.idsOf(CarriageEntitySnapshot.within(ents, new Vec3i(9, 7, 7))));
        assertEquals(before, CarriageEntitySnapshot.within(ents, new Vec3i(13, 9, 7)), "all of it fits");
        assertEquals(before, ents, "the list handed in is not changed");
    }

    @Test
    void anEmptyOrNullListIsTheSameFingerprint() {
        assertEquals(CarriageEntitySnapshot.decorFingerprint(null),
            CarriageEntitySnapshot.decorFingerprint(new ListTag()));
    }

    @Test
    void placingDecorChangesTheFingerprint() {
        ListTag before = ents(ent("minecraft:armor_stand", 1.5, 0, 1.5, null));
        ListTag after = ents(
            ent("minecraft:armor_stand", 1.5, 0, 1.5, null),
            ent("minecraft:item_frame", 3.5, 2.5, 0.06, null));

        assertNotEquals(CarriageEntitySnapshot.decorFingerprint(before),
            CarriageEntitySnapshot.decorFingerprint(after));
    }

    @Test
    void movingOrRenamingDecorChangesTheFingerprint() {
        ListTag at = ents(ent("minecraft:painting", 2.5, 2, 0.5, null));
        ListTag moved = ents(ent("minecraft:painting", 4.5, 2, 0.5, null));
        ListTag named = ents(ent("minecraft:armor_stand", 2.5, 2, 0.5, "Conductor"));
        ListTag renamed = ents(ent("minecraft:armor_stand", 2.5, 2, 0.5, "Driver"));

        assertNotEquals(CarriageEntitySnapshot.decorFingerprint(at),
            CarriageEntitySnapshot.decorFingerprint(moved));
        assertNotEquals(CarriageEntitySnapshot.decorFingerprint(named),
            CarriageEntitySnapshot.decorFingerprint(renamed));
    }

    @Test
    void aMobWanderingDoesNotChangeTheFingerprint() {
        // The whole point: a villager pacing the carriage must not re-upload the build every 30 seconds.
        ListTag here = ents(
            ent("minecraft:armor_stand", 1.5, 0, 1.5, null),
            ent("minecraft:villager", 2.0, 0, 2.0, null));
        ListTag there = ents(
            ent("minecraft:armor_stand", 1.5, 0, 1.5, null),
            ent("minecraft:villager", 5.4, 0, 3.1, null));

        assertEquals(CarriageEntitySnapshot.decorFingerprint(here),
            CarriageEntitySnapshot.decorFingerprint(there));
    }

    @Test
    void theOrderEntitiesAreListedInDoesNotMatter() {
        // The live scan and a captured list enumerate the same carriage in different orders; an
        // order-sensitive fingerprint would report an edit on every sweep.
        CompoundTag stand = ent("minecraft:armor_stand", 1.5, 0, 1.5, null);
        CompoundTag frame = ent("minecraft:item_frame", 3.5, 2.5, 0.06, null);

        assertEquals(CarriageEntitySnapshot.decorFingerprint(ents(stand, frame)),
            CarriageEntitySnapshot.decorFingerprint(ents(frame, stand)));
    }

    @Test
    void driftWithinAThirdOfABlockIsIgnoredButADeliberateNudgeIsNot() {
        // Positions are quantised to thirds of a block: drift inside one bucket reads as "unchanged",
        // a real reposition crosses buckets. (A value sitting exactly on a bucket edge can of course
        // fall either side — decor entities don't drift at all, so nothing rides on that case.)
        ListTag at = ents(ent("minecraft:armor_stand", 1.6, 0, 1.6, null));
        ListTag jittered = ents(ent("minecraft:armor_stand", 1.62, 0, 1.58, null));
        ListTag nudged = ents(ent("minecraft:armor_stand", 2.6, 0, 1.6, null));

        assertEquals(CarriageEntitySnapshot.decorFingerprint(at),
            CarriageEntitySnapshot.decorFingerprint(jittered));
        assertNotEquals(CarriageEntitySnapshot.decorFingerprint(at),
            CarriageEntitySnapshot.decorFingerprint(nudged));
    }

    @Test
    void idsOfListsEveryCapturedEntityInOrder() {
        assertEquals(List.of("minecraft:armor_stand", "minecraft:villager"),
            CarriageEntitySnapshot.idsOf(ents(
                ent("minecraft:armor_stand", 0, 0, 0, null),
                ent("minecraft:villager", 1, 0, 1, null))));
        assertEquals(List.of(), CarriageEntitySnapshot.idsOf(null));
    }

    @Test
    void aDriftingGroupsEntitiesAreSlottedIntoTheCarriageTheyStandIn() {
        // Three 9-long carriages: x in [0,9) is the first, [9,18) the second, [18,27) the third.
        assertEquals(0, CarriageEntitySnapshot.carriageSlotOf(ent("e", 0.5, 1, 1, null), 9, 3));
        assertEquals(1, CarriageEntitySnapshot.carriageSlotOf(ent("e", 9.0, 1, 1, null), 9, 3));
        assertEquals(2, CarriageEntitySnapshot.carriageSlotOf(ent("e", 26.9, 1, 1, null), 9, 3));
        // Hanging decor can sit a hair outside the box; it stays with the nearest carriage.
        assertEquals(0, CarriageEntitySnapshot.carriageSlotOf(ent("e", -0.1, 1, 1, null), 9, 3));
        assertEquals(2, CarriageEntitySnapshot.carriageSlotOf(ent("e", 27.2, 1, 1, null), 9, 3));
        // A one-carriage build never moves an entity off its carriage.
        assertEquals(0, CarriageEntitySnapshot.carriageSlotOf(ent("e", 15, 1, 1, null), 9, 1));
    }

    @Test
    void onlyAnAuthoredBuildCarriesItsPlayerMobs() {
        String playerMob = ContentsDespawnController.PLAYER_MOB_ID;
        assertTrue(CarriageEntitySnapshot.mayCarry(playerMob, false, CarriageEntitySnapshot.Rule.AUTHORED),
            "the author placed it");
        assertFalse(CarriageEntitySnapshot.mayCarry(playerMob, false, CarriageEntitySnapshot.Rule.DRIFTING),
            "it wandered aboard somebody's run");
    }

    @Test
    void noRuleCarriesAnEchoOrAnExcludedType() {
        for (CarriageEntitySnapshot.Rule rule : CarriageEntitySnapshot.Rule.values()) {
            assertFalse(CarriageEntitySnapshot.mayCarry(ContentsDespawnController.PLAYER_MOB_ID, true, rule),
                "an echo is a real player's name and skin");
            assertFalse(CarriageEntitySnapshot.mayCarry("dungeontrain:riding_trader", false, rule));
            assertFalse(CarriageEntitySnapshot.mayCarry("dungeontrain:plant_tag", false, rule), "a viewer's name");
            assertFalse(CarriageEntitySnapshot.mayCarry("minecraft:wither", false, rule));
            assertTrue(CarriageEntitySnapshot.mayCarry("minecraft:villager", false, rule));
        }
    }

    @Test
    void aPlayerMobLosesItsWorldAndKeepsItsDesign() {
        List<String> world = List.of("Feelings", "ExploredBlocks", "ExploredEntities", "TrainPairPartner",
            "StayNear", "Drafts", "DraftsRecord");
        List<String> design = List.of("Friendliness", "CustomName", "SkinIndex", "HandItems", "Inventory", "Tags");
        CompoundTag rider = playerMob(world, design);
        CompoundTag horse = new CompoundTag();
        horse.putString("id", "minecraft:horse");
        horse.putInt("Feelings", 1); // another mod's key of the same name is not ours to take
        ListTag passengers = new ListTag();
        passengers.add(rider);
        horse.put("Passengers", passengers);

        CarriageEntitySnapshot.stripPlayerMobWorldData(horse);

        assertTrue(horse.contains("Feelings"), "only a PlayerMob's data is cleaned");
        CompoundTag cleaned = horse.getList("Passengers", Tag.TAG_COMPOUND).getCompound(0);
        for (String key : world) assertFalse(cleaned.contains(key), key);
        for (String key : design) assertTrue(cleaned.contains(key), key);
    }

    private static CompoundTag playerMob(List<String> world, List<String> design) {
        CompoundTag mob = new CompoundTag();
        mob.putString("id", ContentsDespawnController.PLAYER_MOB_ID);
        for (String key : world) mob.putInt(key, 1);
        for (String key : design) mob.putInt(key, 1);
        return mob;
    }

    private static final BlockPos ORIGIN = new BlockPos(20_480_000, 126, 20_480_000);
    private static final CarriageDims DIMS = new CarriageDims(9, 7, 7);

    /** A train standing at world (100, 80, 0): what Sable's conversion does, mutation included. */
    private static Vector3d worldToShip(Vector3d world) {
        return world.sub(100, 80, 0).add(ORIGIN.getX(), ORIGIN.getY(), ORIGIN.getZ());
    }

    @Test
    void decorKeptInThePlotAndDecorInTheWorldGiveTheSameOffset() {
        double[] want = {6.5, 2.5, 4.03125};
        Vector3d inPlot = new Vector3d(want[0], want[1], want[2]).add(ORIGIN.getX(), ORIGIN.getY(), ORIGIN.getZ());
        Vector3d inWorld = new Vector3d(106.5, 82.5, 4.03125);

        assertArrayEquals(want,
            CarriageEntitySnapshot.shipOffset(inPlot, ORIGIN, DIMS, CarriageEntitySnapshotTest::worldToShip), 1e-6);
        assertArrayEquals(want,
            CarriageEntitySnapshot.shipOffset(inWorld, ORIGIN, DIMS, CarriageEntitySnapshotTest::worldToShip), 1e-6);
        assertEquals(106.5, inWorld.x, "the position handed in is not changed");
    }

    @Test
    void decorOfTheNextCarriageIsOutsideInEitherSpace() {
        Vector3d nextInPlot = new Vector3d(ORIGIN.getX() + 12.5, ORIGIN.getY() + 2.5, ORIGIN.getZ() + 1);

        assertNull(CarriageEntitySnapshot.shipOffset(nextInPlot, ORIGIN, DIMS, CarriageEntitySnapshotTest::worldToShip));
        assertNull(CarriageEntitySnapshot.shipOffset(new Vector3d(112.5, 82.5, 1), ORIGIN, DIMS,
            CarriageEntitySnapshotTest::worldToShip));
    }

    private static ListTag frame(String item, int rotation) {
        CompoundTag e = ent("minecraft:item_frame", 3.5, 2.5, 0.06, null);
        CompoundTag n = new CompoundTag();
        if (item != null) {
            CompoundTag stack = new CompoundTag();
            stack.putString("id", item);
            stack.putInt("count", 1);
            n.put("Item", stack);
        }
        n.putByte("ItemRotation", (byte) rotation);
        e.put("n", n);
        return ents(e);
    }

    @Test
    void fillingTurningOrEmptyingAFrameChangesTheFingerprint() {
        long empty = CarriageEntitySnapshot.decorFingerprint(frame(null, 0));
        long sword = CarriageEntitySnapshot.decorFingerprint(frame("minecraft:diamond_sword", 0));

        assertNotEquals(empty, sword);
        assertNotEquals(sword, CarriageEntitySnapshot.decorFingerprint(frame("minecraft:golden_apple", 0)));
        assertNotEquals(sword, CarriageEntitySnapshot.decorFingerprint(frame("minecraft:diamond_sword", 2)));
        assertEquals(sword, CarriageEntitySnapshot.decorFingerprint(frame("minecraft:diamond_sword", 0)));
    }

    @Test
    void aFrameHangsOnTheBlockItIsSpawnedAtAndOtherEntitiesGainNothing() {
        CompoundTag frame = new CompoundTag();
        frame.putInt("TileX", 7);
        frame.putInt("TileY", 7);
        frame.putInt("TileZ", 7);
        CompoundTag stand = new CompoundTag();

        CarriageEntitySnapshot.moveAnchorTo(frame, ORIGIN);
        CarriageEntitySnapshot.moveAnchorTo(stand, ORIGIN);

        assertEquals(ORIGIN, new BlockPos(frame.getInt("TileX"), frame.getInt("TileY"), frame.getInt("TileZ")));
        assertTrue(stand.isEmpty());
    }

    @Test
    void onlyAFrameLeftInTheWorldIsPutBack() {
        Vector3d wall = new Vector3d(20_480_006.5, 128.5, 20_480_004.03125);

        assertFalse(TrainStaticContentsCarrier.isOffItsWall(wall.x, wall.y, wall.z, wall));
        assertTrue(TrainStaticContentsCarrier.isOffItsWall(106.5, 82.5, 4.03125, wall));
    }
}
