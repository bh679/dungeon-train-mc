package games.brennan.dungeontrain.cheat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import games.brennan.dungeontrain.command.CustomContentCommand;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who one player's cheat reaches, and which commands count as having happened at all. No live server. */
class ActionReachTest {

    private static final int GUEST = 0;
    private static final int OPERATOR = 2;

    private static CommandDispatcher<CommandSourceStack> dispatcher;

    @BeforeAll
    static void buildTree() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        dispatcher = new CommandDispatcher<>();
        dispatcher.register(Commands.literal("give").requires(s -> s.hasPermission(OPERATOR))
            .then(Commands.argument("count", IntegerArgumentType.integer()).executes(c -> 1)));
        dispatcher.register(Commands.literal("roll")
            .then(Commands.argument("sides", IntegerArgumentType.integer()).executes(c -> 1)));
        dispatcher.register(Commands.literal("relay").requires(s -> s.hasPermission(OPERATOR))
            .then(Commands.literal("run").redirect(dispatcher.getRoot())));
        CustomContentCommand.register(dispatcher);
    }

    private static CommandSourceStack source(int level) {
        return new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, level, "test",
            Component.literal("test"), null, null);
    }

    private static boolean wouldRun(String command, int level) {
        return CommandAllowlist.wouldRun(dispatcher.parse(command, source(level)));
    }

    @Test
    @DisplayName("A made-up command would not run, whoever types it")
    void unknownCommand() {
        assertFalse(wouldRun("foo", GUEST));
        assertFalse(wouldRun("foo", OPERATOR));
        assertFalse(wouldRun("", GUEST));
    }

    @Test
    @DisplayName("A command the sender has no permission for would not run, though it reads as a cheat")
    void noPermission() {
        assertTrue(CommandAllowlist.taints("give 1"));
        assertFalse(wouldRun("give 1", GUEST));
        assertFalse(wouldRun("give", GUEST));
        assertTrue(wouldRun("give 1", OPERATOR));
    }

    @Test
    @DisplayName("Half-typed, mistyped and over-long commands would not run")
    void badArguments() {
        assertFalse(wouldRun("give", OPERATOR));
        assertFalse(wouldRun("give lots", OPERATOR));
        assertFalse(wouldRun("give 1 2", OPERATOR));
        assertFalse(wouldRun("roll", GUEST));
        assertTrue(wouldRun("roll 6", GUEST));
    }

    @Test
    @DisplayName("Through a redirect, the inner command decides")
    void redirected() {
        assertTrue(wouldRun("relay run give 1", OPERATOR));
        assertFalse(wouldRun("relay run", OPERATOR));
        assertFalse(wouldRun("relay run give", OPERATOR));
        assertFalse(wouldRun("relay run give 1", GUEST));
    }

    @Test
    @DisplayName("Only the host, or someone with cheats, answers for the world")
    void answersForWorld() {
        assertTrue(ActionReach.answersForWorld(true, false));
        assertTrue(ActionReach.answersForWorld(false, true));
        assertFalse(ActionReach.answersForWorld(false, false));
        assertTrue(ActionReach.answersForWorld(source(OPERATOR)));
        assertFalse(ActionReach.answersForWorld(source(GUEST)));
    }

    @Test
    @DisplayName("Alone means the owner, not open to LAN, with nobody else on")
    void aloneInOwnWorld() {
        assertTrue(ActionReach.isAloneInOwnWorld(true, false, 1));
        assertFalse(ActionReach.isAloneInOwnWorld(true, true, 1));
        assertFalse(ActionReach.isAloneInOwnWorld(true, false, 2));
        assertFalse(ActionReach.isAloneInOwnWorld(false, false, 1));
    }

    @Test
    @DisplayName("A guest may ask about custom content but not switch it")
    void customContentSwitch() {
        assertFalse(wouldRun("customcontent on", GUEST));
        assertFalse(wouldRun("customcontent off", GUEST));
        assertTrue(wouldRun("customcontent status", GUEST));
        assertTrue(wouldRun("customcontent", GUEST));
        assertTrue(wouldRun("customcontent on", OPERATOR));
        assertTrue(wouldRun("customcontent off", OPERATOR));
    }

    @Test
    @DisplayName("A guest stamped alone still reaches the world by a later real cheat, on integrated servers")
    void lateSpread() {
        assertTrue(RunIntegrity.spreadsLate(false, true));
        assertFalse(RunIntegrity.spreadsLate(false, false));
        assertFalse(RunIntegrity.spreadsLate(true, true));
    }

    @Test
    @DisplayName("A guest stamped alone does not mark the world by logging in again")
    void loginSpread() {
        assertFalse(RunIntegrity.marksWorldAtLogin(false, true, false, true));
        assertTrue(RunIntegrity.marksWorldAtLogin(false, true, false, false));
        assertFalse(RunIntegrity.marksWorldAtLogin(false, true, true, false));
        assertFalse(RunIntegrity.marksWorldAtLogin(false, false, false, false));
        assertFalse(RunIntegrity.marksWorldAtLogin(true, true, false, false));
    }
}
