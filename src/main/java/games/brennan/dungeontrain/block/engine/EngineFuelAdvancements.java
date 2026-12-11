package games.brennan.dungeontrain.block.engine;

import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import games.brennan.dungeontrain.event.SharedCarriageGate;
import games.brennan.dungeontrain.train.SharedBuild;
import games.brennan.dungeontrain.train.SharedCarriageMessage;
import games.brennan.dungeontrain.train.SharedRoomRegistry;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * Who gets credit when coal goes into a cold Drifting Engine Block, and what they get.
 *
 * <ul>
 *   <li>{@value #ENGINE} — the engine itself went from no coal to some.</li>
 *   <li>{@value #CARRIAGE} / {@value #ROOM} — the whole drifting carriage / dimensional room went from no
 *       fuel to some: it can drift on again. The player feeding it also sees the "engine catches" line.</li>
 * </ul>
 *
 * <p>A fuel change carries no player, so the credit goes to whoever has THIS engine's screen open when it
 * happens. A hopper or a command filling it credits nobody. The advancements, like every drifting-carriage
 * one, promise a stranger will see the result, so they also need {@link SharedCarriageGate#canContribute};
 * the flavour line does not.</p>
 */
public final class EngineFuelAdvancements {

    static final String ENGINE = "drift_fuel_engine";
    static final String CARRIAGE = "drift_fuel_carriage";
    static final String ROOM = "drift_fuel_room";

    private EngineFuelAdvancements() {}

    /** Whether a build's fuel just went from none to some: its engine fire has caught. */
    static boolean caught(int buildBefore, int buildAfter) {
        return buildBefore == 0 && buildAfter > 0;
    }

    /** The action ids a fuel change earns, in grant order. Pure, for the test. */
    static List<String> actions(int engineBefore, int engineAfter, int buildBefore, int buildAfter, boolean room) {
        List<String> out = new ArrayList<>(2);
        if (engineBefore == 0 && engineAfter > 0) out.add(ENGINE);
        if (caught(buildBefore, buildAfter)) out.add(room ? ROOM : CARRIAGE);
        return List.copyOf(out);
    }

    /**
     * The build's fuel before this change. Normally its tracked count; when that is unknown (-1, a build
     * placed before this session knew it), worked back from the new total and this engine's own change.
     */
    static int buildBefore(int tracked, int total, int engineBefore, int engineAfter) {
        return tracked >= 0 ? tracked : Math.max(0, total - (engineAfter - engineBefore));
    }

    /** Credit the players feeding {@code engine}, after its build's fuel went {@code buildBefore → buildAfter}. */
    static void onFuelled(ServerLevel level, EngineBlockEntity engine, SharedBuild build,
                          int engineBefore, int engineAfter, int buildBefore, int buildAfter) {
        boolean room = build instanceof SharedRoomRegistry.Instance;
        List<String> ids = actions(engineBefore, engineAfter, buildBefore, buildAfter, room);
        if (ids.isEmpty() || level.getServer() == null) return;
        boolean caught = caught(buildBefore, buildAfter);
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (!(player.containerMenu instanceof EngineMenu menu) || !menu.isFor(engine)) continue;
            if (caught) player.sendSystemMessage(room
                    ? SharedCarriageMessage.catchesRoom(level.getRandom())
                    : SharedCarriageMessage.catchesCarriage(level.getRandom()));
            if (!SharedCarriageGate.canContribute(player)) continue;
            for (String id : ids) ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(player, id);
        }
    }
}
