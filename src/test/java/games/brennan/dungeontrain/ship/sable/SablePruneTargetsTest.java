package games.brennan.dungeontrain.ship.sable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Pins the two Sable methods DT's background closes depend on to the Sable jar DT is built against.
 * {@code mixin/SubLevelStoragePruneMixin}'s wrappers are {@code require = 0}, so without this a Sable bump
 * could bring the autosave stall back unnoticed; and DT repeats {@code SubLevelStorageFile.close()}
 * step by step, so a step added there must be added to {@code SubLevelStorageFileNoDsyncMixin} too.
 */
final class SablePruneTargetsTest {

    private static final String STORAGE = "dev/ryanhcode/sable/sublevel/storage/serialization/SubLevelStorage";
    private static final String FILE = "dev/ryanhcode/sable/sublevel/storage/region/SubLevelStorageFile";
    private static final String REGION = "dev/ryanhcode/sable/sublevel/storage/region/SubLevelRegionFile";

    @Test
    @DisplayName("pruneCache still closes one storage file and one region file")
    void pruneCacheMakesTheTwoWrappedCloses() throws IOException {
        List<String> closes = calls(STORAGE, "pruneCache").stream().filter(c -> c.endsWith(".close")).toList();
        assertEquals(List.of(FILE + ".close", REGION + ".close"), closes);
    }

    @Test
    @DisplayName("close() still only pads, syncs and closes, and region files don't override it")
    void closeIsStillPadSyncClose() throws IOException {
        Set<String> steps = new TreeSet<>(calls(FILE, "close"));
        assertEquals(new TreeSet<>(Set.of(
            FILE + ".padOrTruncateToFullSector",
            "java/nio/channels/FileChannel.force",
            "java/nio/channels/FileChannel.close")), steps);
        assertEquals(0, read(REGION).methods.stream().filter(m -> m.name.equals("close")).count());
    }

    private static List<String> calls(String owner, String method) throws IOException {
        MethodNode node = read(owner).methods.stream()
            .filter(m -> m.name.equals(method) && m.desc.equals("()V")).findFirst().orElse(null);
        assertNotNull(node, owner + "." + method + "()V is gone");
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : node.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
        }
        return calls;
    }

    private static ClassNode read(String name) throws IOException {
        try (InputStream in = SablePruneTargetsTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
            assertNotNull(in, name + " is not on the test classpath");
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        }
    }
}
