package games.brennan.dungeontrain.command;

import games.brennan.dungeontrain.editor.workbench.WorkbenchTestScratch;
import games.brennan.dungeontrain.portal.PortalTestPending;
import games.brennan.dungeontrain.portal.PortalTestSession;
import games.brennan.dungeontrain.train.CarriageTestSession;
import net.minecraft.commands.CommandSourceStack;

import java.util.Map;
import java.util.UUID;

/**
 * Runs Test the Carriage on a scratch template: the one place that knows which of the editor's tests
 * stands a given kind up. The Workbench's Test button and Review Builds both come through here, so a
 * build is stood up for a reviewer exactly as it is for the developer.
 *
 * <p>Checks nobody's permission. Whoever calls it decides who may.</p>
 */
public final class ScratchTests {

    private ScratchTests() {}

    /**
     * Stand {@code in} up and put the source's player in it, leaving any test they were in.
     *
     * @return 0 when it was refused. 1 may also mean "waiting": a room built on sampled terrain is stood
     *         up a few ticks later, and {@link #isPending} says so meanwhile
     */
    public static int run(CommandSourceStack source, WorkbenchTestScratch.Installed in) {
        String scratchId = in.scratchId();
        return switch (in.scene()) {
            case CARRIAGE -> CarriageTestCommand.runTest(source, CarriageTestSession.Kind.CARRIAGE, scratchId, false);
            case CONTENTS -> CarriageTestCommand.runTest(source, CarriageTestSession.Kind.CONTENTS, scratchId, false);
            case WHOLE_GROUP -> CarriageTestCommand.runTest(source, CarriageTestSession.Kind.WHOLE_GROUP, scratchId, false);
            case TRACK -> in.trackModelId()
                .map(model -> CarriageTestCommand.runTrackCommand(source, model, scratchId)).orElse(0);
            case PORTAL_ROOM -> PortalTestCommand.runTest(source, scratchId, false);
        };
    }

    /** Re-roll everything in the running test, as the Reseed button does. */
    public static int reroll(CommandSourceStack source) {
        return PortalTestCommand.runRestamp(source, TestReroll.ALL);
    }

    /**
     * Leave the running test for where the player came from, and take the copy down. Never lands them in
     * the tested template's own plot, as the author's Back can: a scratch template has none.
     */
    public static int back(CommandSourceStack source, UUID player) {
        if (CarriageTestSession.has(player)) {
            PortalTestPending.cancel(player);
            return CarriageTestCommand.runBack(source, false);
        }
        return PortalTestCommand.runBack(source);
    }

    /** The template the player is standing in a test of, or empty. A track test's names its piece too. */
    public static String standing(UUID player) {
        CarriageTestSession.Session carriage = CarriageTestSession.get(player);
        if (carriage != null) return carriage.templateId();
        PortalTestSession.Session room = PortalTestSession.get(player);
        return room == null ? "" : room.roomName();
    }

    /** Forget a room the player asked for that is still waiting on its terrain. */
    public static void withdrawPending(UUID player) {
        PortalTestPending.cancel(player);
    }

    /** Whether a room the player asked for is still waiting on its terrain. */
    public static boolean isPending(UUID player) {
        return PortalTestPending.entries().stream().map(Map.Entry::getKey).anyMatch(player::equals);
    }
}
