package games.brennan.dungeontrain.ship.sable;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the shape of Sable's {@code saveAll} that {@code mixin/SubLevelHoldingChunkMapKeepLiveMixin}
 * relies on: a live sub-level's chunk is marked once, before the save drops every chunk waiting in
 * {@code queuedUnloads}. If Sable changes this, check whether the mixin is still right or still needed.
 */
final class SableKeepLiveChunkTargetsTest {

    private static final String MAP = "dev/ryanhcode/sable/sublevel/storage/holding/SubLevelHoldingChunkMap";
    private static final String CHUNK = "dev/ryanhcode/sable/sublevel/storage/holding/SubLevelHoldingChunk";
    private static final String MARK = "call " + CHUNK + ".markKeepLoaded";
    private static final String QUEUE = "field queuedUnloads";

    private static ClassNode map;

    @BeforeAll
    static void readSable() throws IOException {
        try (InputStream in = SableKeepLiveChunkTargetsTest.class.getClassLoader().getResourceAsStream(MAP + ".class")) {
            assertNotNull(in, MAP + " is not on the test classpath");
            map = new ClassNode();
            new ClassReader(in).accept(map, 0);
        }
    }

    @Test
    @DisplayName("saveAll marks a live sub-level's chunk once, before it touches the waiting chunks")
    void saveMarksOnceBeforeDropping() {
        List<String> steps = steps("saveAll");
        assertEquals(1, steps.stream().filter(MARK::equals).count());
        assertTrue(steps.contains(QUEUE), "saveAll no longer uses queuedUnloads");
        assertTrue(steps.indexOf(MARK) < steps.indexOf(QUEUE), "saveAll uses queuedUnloads before marking");
    }

    @Test
    @DisplayName("the waiting chunks are still an ObjectSet field the mixin can shadow")
    void waitingChunksFieldUnchanged() {
        assertEquals(1, map.fields.stream()
            .filter(f -> f.name.equals("queuedUnloads") && f.desc.equals("Lit/unimi/dsi/fastutil/objects/ObjectSet;"))
            .count());
    }

    private static List<String> steps(String method) {
        MethodNode node = map.methods.stream()
            .filter(m -> m.name.equals(method) && m.desc.equals("()V")).findFirst().orElse(null);
        assertNotNull(node, MAP + "." + method + "()V is gone");
        List<String> steps = new ArrayList<>();
        for (AbstractInsnNode insn : node.instructions) {
            if (insn instanceof MethodInsnNode call) steps.add("call " + call.owner + "." + call.name);
            else if (insn instanceof FieldInsnNode field) steps.add("field " + field.name);
        }
        return steps;
    }
}
