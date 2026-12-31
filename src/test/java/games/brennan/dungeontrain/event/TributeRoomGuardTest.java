package games.brennan.dungeontrain.event;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TributeRoomGuardTest {

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void fireHoppersAndPistonsNeverGoIntoALiveRoom() {
        assertTrue(TributeRoomGuard.reachesOriginals(Blocks.FIRE.defaultBlockState()));
        assertTrue(TributeRoomGuard.reachesOriginals(Blocks.SOUL_FIRE.defaultBlockState()));
        assertTrue(TributeRoomGuard.reachesOriginals(Blocks.HOPPER.defaultBlockState()));
        assertTrue(TributeRoomGuard.reachesOriginals(Blocks.PISTON.defaultBlockState()));
        assertTrue(TributeRoomGuard.reachesOriginals(Blocks.STICKY_PISTON.defaultBlockState()));
        assertFalse(TributeRoomGuard.reachesOriginals(Blocks.GLOWSTONE.defaultBlockState()));
        assertFalse(TributeRoomGuard.reachesOriginals(Blocks.OAK_DOOR.defaultBlockState()));
    }

    @Test
    void liveRoomIsLookOnlyForEverything() {
        assertTrue(TributeRoomGuard.denies(true, false, false, false, false));
        assertTrue(TributeRoomGuard.denies(true, false, true, false, false));
    }

    @Test
    void visitOnlyKeepsTheRoomsOwnTv() {
        assertFalse(TributeRoomGuard.denies(false, true, false, true, false));
        assertTrue(TributeRoomGuard.denies(false, true, false, false, false), "someone else's visit is look-only");
        assertTrue(TributeRoomGuard.denies(false, true, true, true, false));
        assertFalse(TributeRoomGuard.denies(false, true, false, true, false), "a TV the visitor put up is any other block");
    }

    @Test
    void blastsSpareEveryTributeRoom() {
        assertTrue(TributeRoomGuard.sparedFromBlast(true, false));
        assertTrue(TributeRoomGuard.sparedFromBlast(false, true), "a visit is saved as it stands");
        assertFalse(TributeRoomGuard.sparedFromBlast(false, false), "anywhere else blows up as usual");
    }

    @Test
    void knowsWhatIsPastTheEdgeOfYourOwnRoom() {
        assertFalse(TributeRoomGuard.pastEdge(true, true, false), "inside the room on a visit");
        assertTrue(TributeRoomGuard.pastEdge(true, false, false), "above it, beside it or in its passages");
        assertTrue(TributeRoomGuard.pastEdge(false, false, true), "over your own room on the train");
        assertFalse(TributeRoomGuard.pastEdge(false, false, false), "anywhere else");
    }

    @Test
    void anywhereElseIsFree() {
        assertFalse(TributeRoomGuard.denies(false, false, true, false, false));
        assertFalse(TributeRoomGuard.denies(false, false, false, false, false));
    }

    @Test
    void ownerBuildsInTheirLiveRoom() {
        assertFalse(TributeRoomGuard.denies(true, false, false, false, true));
        assertTrue(TributeRoomGuard.denies(true, false, false, false, false));
    }

    @Test
    void ownerPlacesIntoAirAndTakesOutOnlyWhatTheyPlaced() {
        assertTrue(TributeRoomGuard.ownLiveBuild(true, true, true, false), "place into air");
        assertFalse(TributeRoomGuard.ownLiveBuild(true, true, false, false), "place over an original block");
        assertTrue(TributeRoomGuard.ownLiveBuild(true, false, false, true), "break own block");
        assertFalse(TributeRoomGuard.ownLiveBuild(true, false, false, false), "break an original block");
        assertFalse(TributeRoomGuard.ownLiveBuild(false, true, true, true), "not the owner");
        assertFalse(TributeRoomGuard.ownLiveBuild(false, false, false, true), "not the owner");
    }

    @Test
    void visitorPlacesIntoAirAndTakesOutOnlyTheirOwnBlock() {
        assertTrue(TributeRoomGuard.guestBuild(false, true, true, false), "place into air");
        assertFalse(TributeRoomGuard.guestBuild(false, true, false, false), "place over an original block");
        assertTrue(TributeRoomGuard.guestBuild(false, false, false, true), "break their own block");
        assertFalse(TributeRoomGuard.guestBuild(false, false, false, false), "break an original, or another visitor's");
        assertFalse(TributeRoomGuard.guestBuild(true, true, true, false), "the owner's blocks stay: never a visitor's");
        assertFalse(TributeRoomGuard.guestBuild(true, false, false, true), "the owner's blocks stay: never a visitor's");
    }

    @Test
    void aBlockIsNeverBothTheOwnersAndAVisitors() {
        for (boolean isOwner : new boolean[] {true, false}) {
            assertFalse(TributeRoomGuard.ownLiveBuild(isOwner, true, true, false) && TributeRoomGuard.guestBuild(isOwner, true, true, false),
                "a saved block and a visitor's are never the same block");
        }
    }

    @Test
    void visitorsNeverPlaceWhatCouldNotComeOutAgain() {
        assertTrue(TributeRoomGuard.guestRefused(Blocks.TNT.defaultBlockState()));
        assertTrue(TributeRoomGuard.guestRefused(Blocks.SAND.defaultBlockState()));
        assertTrue(TributeRoomGuard.guestRefused(Blocks.ANVIL.defaultBlockState()));
        assertTrue(TributeRoomGuard.guestRefused(Blocks.REDSTONE_BLOCK.defaultBlockState()), "would empty the room's droppers");
        assertTrue(TributeRoomGuard.guestRefused(Blocks.LEVER.defaultBlockState()));
        assertTrue(TributeRoomGuard.guestRefused(Blocks.REDSTONE_TORCH.defaultBlockState()));
        assertTrue(TributeRoomGuard.guestRefused(Blocks.CHEST.defaultBlockState()), "would fill from the room's hopper");
        assertTrue(TributeRoomGuard.guestRefused(Blocks.SHULKER_BOX.defaultBlockState()));
        assertFalse(TributeRoomGuard.guestRefused(Blocks.STONE.defaultBlockState()));
        assertFalse(TributeRoomGuard.guestRefused(Blocks.GLASS.defaultBlockState()));
        assertFalse(TributeRoomGuard.guestRefused(Blocks.OAK_DOOR.defaultBlockState()));
        assertFalse(TributeRoomGuard.guestRefused(Blocks.TORCH.defaultBlockState()));
    }

    @Test
    void liveRoomDecorIsSparedFromEverythingButTheVoid() {
        assertTrue(TributeRoomGuard.sparedFromHarm(true, false, false, false));
        assertFalse(TributeRoomGuard.sparedFromHarm(true, false, true, true), "/kill and the void still get through");
        assertTrue(TributeRoomGuard.sparedFromHarm(false, true, true, false), "a blast takes no decor on a visit");
        assertFalse(TributeRoomGuard.sparedFromHarm(false, true, false, false), "the visitor's own hand does");
        assertFalse(TributeRoomGuard.sparedFromHarm(false, true, true, true), "/kill gets through on a visit too");
        assertFalse(TributeRoomGuard.sparedFromHarm(false, false, true, false), "outside a live room, decor breaks as usual");
    }

    /** A photo frame's rule is the breaking one: {@code denies} with {@code ownLiveBuild} of the frame's master cell. */
    private static boolean frameDenied(boolean live, boolean isOwner, boolean placedByOwner, boolean visit, boolean ownVisit) {
        return TributeRoomGuard.denies(live, visit, false, ownVisit, TributeRoomGuard.ownLiveBuild(isOwner, false, false, placedByOwner));
    }

    @Test
    void photosAreOnlyTheOwnersToChangeAndOnlyInFramesTheyPlaced() {
        assertTrue(frameDenied(true, false, false, false, false), "a visitor, at the room's own frame");
        assertTrue(frameDenied(true, false, true, false, false), "a visitor, at a frame the owner just placed");
        assertTrue(frameDenied(true, true, false, false, false), "the owner, at a frame that was already there");
        assertFalse(frameDenied(true, true, true, false, false), "the owner, at a frame they placed");
    }

    @Test
    void photosAreFreeInYourOwnVisitAndEverywhereElse() {
        assertFalse(frameDenied(false, false, false, true, true), "your own death visit");
        assertTrue(frameDenied(false, false, false, true, false), "somebody else's death visit");
        assertFalse(frameDenied(false, false, false, false, false), "the editor, and frames outside tribute rooms");
    }

    @Test
    void lookOnlyRoomsLetYouWalkThroughAndReadOnly() {
        assertTrue(TributeRoomGuard.passage(Blocks.OAK_DOOR.defaultBlockState()));
        assertTrue(TributeRoomGuard.passage(Blocks.SPRUCE_TRAPDOOR.defaultBlockState()));
        assertTrue(TributeRoomGuard.passage(Blocks.BIRCH_FENCE_GATE.defaultBlockState()));
        for (var block : new net.minecraft.world.level.block.Block[] {Blocks.FLOWER_POT, Blocks.POTTED_POPPY, Blocks.COMPOSTER,
                Blocks.LAVA_CAULDRON, Blocks.SWEET_BERRY_BUSH, Blocks.BEEHIVE, Blocks.CAKE, Blocks.CANDLE, Blocks.NOTE_BLOCK,
                Blocks.CHISELED_BOOKSHELF, Blocks.DECORATED_POT, Blocks.CRAFTING_TABLE, Blocks.CHEST, Blocks.LEVER,
                Blocks.STONE_BUTTON, Blocks.RED_BED, Blocks.LECTERN}) {
            var state = block.defaultBlockState();
            assertFalse(TributeRoomGuard.blockUseAllowed(TributeRoomGuard.passage(state), TributeRoomGuard.readsLectern(state), false),
                block.toString());
        }
        var withBook = Blocks.LECTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LecternBlock.HAS_BOOK, true);
        assertTrue(TributeRoomGuard.readsLectern(withBook));
        assertFalse(TributeRoomGuard.readsLectern(Blocks.LECTERN.defaultBlockState()), "an empty lectern takes a book: refused");
    }

    @Test
    void onlyTheOwnerSwitchesATv() {
        assertTrue(TributeRoomGuard.switchesTv(true, true, false), "the owner, at any TV in their room");
        assertFalse(TributeRoomGuard.switchesTv(false, true, false), "somebody else's room");
        assertFalse(TributeRoomGuard.switchesTv(true, false, false), "not a TV");
        assertFalse(TributeRoomGuard.switchesTv(true, true, true), "sneaking could take the cassette out");
        assertTrue(TributeRoomGuard.blockUseAllowed(false, false, true));
        assertFalse(TributeRoomGuard.blockUseAllowed(false, false, false));
    }

    @Test
    void anItemOnlyActsInALookOnlyRoomToPlaceBlocks() {
        assertTrue(TributeRoomGuard.itemUseAllowed(true, false));
        assertFalse(TributeRoomGuard.itemUseAllowed(false, false));
    }

    @Test
    void onlyTheOwnerHangsAFrameAndOnlyWhereItGoesUpAsBlocks() {
        assertTrue(TributeRoomGuard.hangsOwnFrame(true, true, true));
        assertFalse(TributeRoomGuard.hangsOwnFrame(false, true, true), "somebody else's room");
        assertFalse(TributeRoomGuard.hangsOwnFrame(true, true, false), "it would hang as an entity, which the room never saves");
        assertFalse(TributeRoomGuard.hangsOwnFrame(true, false, true), "not a frame");
        assertTrue(TributeRoomGuard.itemUseAllowed(false, true));
    }
}
