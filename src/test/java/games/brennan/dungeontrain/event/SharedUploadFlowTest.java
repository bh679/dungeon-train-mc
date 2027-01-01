package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.net.relay.SharedCarriageClient.CallStatus;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.Credits;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.Deaths;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.LeaseResult;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
import games.brennan.dungeontrain.train.visits.VisitLog.Visitor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What each answer to a first upload does to the build, and which of them count as "shown here". */
class SharedUploadFlowTest {

    private static final Set<BlockPos> EDITS = Set.of(new BlockPos(1, 2, 3));

    private final List<Integer> uploaded = new ArrayList<>();
    private final SharedRoomRegistry.Instance build = SharedRoomRegistry.register(null, 30, "abandonedroom",
            BlockPos.ZERO, new Vec3i(16, 10, 12), false, false, "", null, null, 0, "stone",
            Credits.EMPTY, Deaths.EMPTY);

    @AfterEach
    void tidy() {
        games.brennan.dungeontrain.cheat.ServerTest.setWorldForTests(false);
        games.brennan.dungeontrain.train.SharedCarriageRegistry.clear();
        SharedRoomRegistry.clear();
    }

    private void answer(Optional<LeaseResult> result, Throwable err) {
        SharedUploadFlow.applySubmitAnswer(build, result, err, EDITS, 7L, 1000L, uploaded::add);
    }

    @Test
    void aNewBuildIsReportedAndLeased() {
        answer(Optional.of(new LeaseResult(42, "tok", false)), null);
        assertEquals(List.of(42), uploaded);
        assertTrue(build.isOnRelay());
        assertEquals(42, build.relayId());
    }

    @Test
    void aBuildUploadedWhileItWasCulledIsStillReported() {
        build.markCulled();
        answer(Optional.of(new LeaseResult(42, "tok", false)), null);
        assertEquals(List.of(42), uploaded);
    }

    @Test
    void anIdenticalBuildHeldElsewhereIsReportedButStaysLocal() {
        answer(Optional.of(new LeaseResult(42, null, true)), null);
        assertEquals(List.of(42), uploaded);
        assertFalse(build.isOnRelay());
    }

    @Test
    void aFailedUploadIsNotReportedAndRetries() {
        answer(Optional.empty(), null);
        answer(null, new RuntimeException("offline"));
        assertTrue(uploaded.isEmpty());
        assertTrue(build.hasPending(), "the edits are queued again");
        assertFalse(build.isDetached(), "a failed first upload still gets another try");
    }

    private static final java.util.UUID DOG = new java.util.UUID(1, 1);

    private static SharedUploadFlow.CapturedBlob blobWithDog() {
        return new SharedUploadFlow.CapturedBlob("AAAA", "", 7L, null, new games.brennan.dungeontrain.train.PetRoster(5L, Set.of(DOG)));
    }

    private static games.brennan.dungeontrain.train.SharedCarriageRegistry.Instance carriage() {
        games.brennan.dungeontrain.train.SharedCarriageRegistry.clear();
        java.util.UUID ship = new java.util.UUID(3, 3);
        games.brennan.dungeontrain.train.SharedCarriageRegistry.register(null, ship, new java.util.UUID(4, 4), 1,
                BlockPos.ZERO, new games.brennan.dungeontrain.train.CarriageDims(9, 7, 7), "standard", true, false, "",
                42, "tok", 0, "stone", Credits.EMPTY, Deaths.EMPTY);
        return games.brennan.dungeontrain.train.SharedCarriageRegistry.resolve(ship, 0, 0, 0);
    }

    @Test
    void aPetCountsAsSentOnlyWhenTheUploadLands() {
        var inst = carriage();
        inst.setRelayFailing(true);
        SharedUploadFlow.recordLanded(inst, blobWithDog(), 1000L);
        assertEquals(Set.of(DOG), inst.uploadedPetIds());
        assertFalse(inst.isRelayFailing());
        games.brennan.dungeontrain.train.SharedCarriageRegistry.clear();
    }

    private static final Visitor SHY = new Visitor(new java.util.UUID(5, 5), "");
    private static final Visitor GUEST = new Visitor(new java.util.UUID(6, 6), "Guest");

    @Test
    void aFreshBuildBelongsToTheFirstEditorWhoMayBeNamed() {
        assertTrue(SharedUploadFlow.namedEditor(build).isEmpty());
        build.editors().edited(SHY, 0L);
        assertTrue(SharedUploadFlow.namedEditor(build).isEmpty(), "a player who may not be named creates nothing");
        build.editors().edited(GUEST, 1L);
        assertEquals(Optional.of(GUEST), SharedUploadFlow.namedEditor(build));
    }

    @Test
    void onlyAnUploadThatLandedOrLostItsLeaseForgetsItsEditors() {
        assertTrue(SharedUploadFlow.isSettled(CallStatus.OK));
        assertTrue(SharedUploadFlow.isSettled(CallStatus.FORBIDDEN));
        assertTrue(SharedUploadFlow.isSettled(CallStatus.UNKNOWN));
        assertFalse(SharedUploadFlow.isSettled(CallStatus.ERROR));
        assertFalse(SharedUploadFlow.isSettled(null));
    }

    @Test
    void aBlockChangeCreditsWhoJustClicked() {
        long now = System.currentTimeMillis();
        build.editors().touched(GUEST, now);
        build.enqueue(new BlockPos(1, 1, 1));
        assertEquals(List.of(GUEST), build.editors().take(false));
    }

    /** A capture that must not be asked: nothing may leave this world, so nothing is read for it. */
    private static final SharedUploadFlow.Capture NEVER = new SharedUploadFlow.Capture() {
        @Override public SharedUploadFlow.CapturedBlob full() { throw new AssertionError("captured"); }
        @Override public SharedUploadFlow.CapturedBlob delta(Set<BlockPos> drained) { throw new AssertionError("captured"); }
    };

    @Test
    void aServerTestWorldSendsNothingBack() {
        assertTrue(SharedCarriageGate.sendsBack());
        games.brennan.dungeontrain.cheat.ServerTest.setWorldForTests(true);
        assertFalse(SharedCarriageGate.sendsBack());

        SharedUploadFlow.submitFresh(build, NEVER, null, EDITS, GUEST, "stone", "normal", uploaded::add);
        SharedUploadFlow.flushDelta(build, NEVER, EDITS, true);
        SharedUploadFlow.saveFull(build, NEVER);
        SharedUploadFlow.heartbeat(build);
        build.enqueue(new BlockPos(1, 1, 1));
        assertFalse(SharedUploadFlow.finalFlushAndReturn(build, NEVER, true));

        assertFalse(build.isCallInFlight());
        assertTrue(build.isCulled());
        assertTrue(uploaded.isEmpty());
    }

    @Test
    void aBorrowedBuildIsHandedBackOnceAndCanStillBeReported() {
        var inst = carriage();
        List<String> returned = new ArrayList<>();
        SharedUploadFlow.keepHere(inst, (id, token) -> returned.add(id + token));
        SharedUploadFlow.keepHere(inst, (id, token) -> returned.add(id + token));
        assertEquals(List.of("42tok"), returned);
        assertFalse(inst.isOnRelay());
        assertTrue(inst.isDetached());
        assertEquals(42, inst.reportId());
    }

    @Test
    void aBuildMadeHereIsNeverUploaded() {
        SharedUploadFlow.keepHere(build, (id, token) -> { throw new AssertionError("nothing to hand back"); });
        assertTrue(build.isDetached());
    }

    @Test
    void anUploadThatLandsLateIsHandedBackToo() {
        List<Integer> returned = new ArrayList<>();
        SharedUploadFlow.keepHere(build, (id, token) -> returned.add(id));
        answer(Optional.of(new LeaseResult(43, "late", false)), null);
        SharedUploadFlow.keepHere(build, (id, token) -> returned.add(id));
        assertEquals(List.of(43), returned);
        assertFalse(build.isOnRelay());
    }
}
