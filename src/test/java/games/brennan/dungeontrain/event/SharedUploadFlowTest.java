package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.net.relay.SharedCarriageClient.Credits;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.Deaths;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient.LeaseResult;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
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
}
