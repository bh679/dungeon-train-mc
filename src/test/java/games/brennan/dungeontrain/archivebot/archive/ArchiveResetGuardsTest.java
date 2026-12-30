package games.brennan.dungeontrain.archivebot.archive;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Holds the parts of a booked perk reset that need a live player, by reading the compiled methods: the
 * rules {@code ArchiveResetEventsTest} covers are really asked, in time and with their answer used. A
 * booking keeps no difficulty because perk unlocks are one set for all of them, which is held here too.
 */
class ArchiveResetGuardsTest {

    private static final String EVENTS = "games/brennan/dungeontrain/archivebot/archive/ArchiveResetEvents";
    private static final String STORE = "games/brennan/dungeontrain/archivebot/archive/ArchiveStore";
    private static final String PERKS = "games/brennan/dungeonperks/perks/";

    @Test
    void everyDifficultySharesOneSetOfUnlocks() throws IOException {
        List<String> asked = calls(method(PERKS + "PerkProfiles", "key")).stream().map(c -> c.owner + "." + c.name).toList();
        assertEquals(List.of(PERKS + "PerksGate.isTestWorld"), asked,
            "Dungeon Perks picks its save by something new. If that is the difficulty, a booked reset must remember its own");
    }

    @Test
    void bookingAsksItsRulesBeforeSaving() throws IOException {
        MethodNode book = method(EVENTS, "book");
        assertBranchesOn(book, EVENTS, "canBook");
        assertInOrder(book, EVENTS + ".canBook", EVENTS + ".bookedRecord", STORE + ".save");
    }

    @Test
    void aDeathAsksItsRulesBeforeClearingAndSaving() throws IOException {
        MethodNode apply = method(EVENTS, "applyBooked");
        assertBranchesOn(apply, EVENTS, "resetsOnDeath");
        assertInOrder(apply, EVENTS + ".resetsOnDeath", PERKS + "PerkPoints.refundAll", PERKS + "Perks.clearAll",
            EVENTS + ".afterReset", STORE + ".save");
    }

    @Test
    void aReversalAsksItsRulesBeforeSaving() throws IOException {
        MethodNode book = method(EVENTS, "bookReversal");
        assertBranchesOn(book, EVENTS, "canBook");
        assertInOrder(book, EVENTS + ".canBook", EVENTS + ".reversalRecord", STORE + ".save");
    }

    @Test
    void aDeathSettlesReversalsBeforeLoweringLevels() throws IOException {
        MethodNode apply = method(EVENTS, "applyReversals");
        assertBranchesOn(apply, EVENTS, "resetsOnDeath");
        assertInOrder(apply, EVENTS + ".resetsOnDeath", STORE + ".save", PERKS + "PerkPoints.refundAll",
            PERKS + "Perks.setUnlockLevel");
    }

    /** Each of {@code wanted} is called exactly once in {@code method}, in this order. */
    private static void assertInOrder(MethodNode method, String... wanted) {
        List<String> found = calls(method).stream().map(c -> c.owner + "." + c.name)
            .filter(List.of(wanted)::contains).toList();
        assertEquals(List.of(wanted), found, method.name);
    }

    /** The yes or no from {@code owner.name} is what {@code method} decides on next. */
    private static void assertBranchesOn(MethodNode method, String owner, String name) {
        MethodInsnNode call = calls(method).stream()
            .filter(c -> c.owner.equals(owner) && c.name.equals(name)).findFirst().orElse(null);
        assertNotNull(call, method.name + " no longer asks " + name);
        int next = call.getNext().getOpcode();
        assertTrue(next == Opcodes.IFEQ || next == Opcodes.IFNE, method.name + " ignores " + name);
    }

    private static List<MethodInsnNode> calls(MethodNode method) {
        return StreamSupport.stream(method.instructions.spliterator(), false)
            .filter(MethodInsnNode.class::isInstance).map(MethodInsnNode.class::cast).toList();
    }

    private static MethodNode method(String owner, String name) throws IOException {
        try (InputStream in = ArchiveResetGuardsTest.class.getClassLoader().getResourceAsStream(owner + ".class")) {
            assertNotNull(in, owner + " is not on the test classpath");
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG);
            List<MethodNode> named = node.methods.stream().filter(m -> m.name.equals(name)).toList();
            assertEquals(1, named.size(), owner + "." + name);
            return named.getFirst();
        }
    }
}
