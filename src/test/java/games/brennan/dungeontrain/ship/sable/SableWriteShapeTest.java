package games.brennan.dungeontrain.ship.sable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Holds the Sable jar DT is built against to the list of file calls
 * {@code mixin/SubLevelStorageFileAsyncWriteMixin} was written for. If this fails after a Sable bump,
 * read what moved, cover it in the mixin (queue it or wait for the queue first), then update
 * {@link SableWriteShape#EXPECTED}. Until then players' games would quietly write on the server thread.
 */
final class SableWriteShapeTest {

    @Test
    @DisplayName("the Sable DT is built against touches its storage files exactly where the mixin expects")
    void theBuiltAgainstSableMatches() throws IOException {
        assertEquals(SableWriteShape.EXPECTED, SableWriteShape.fileCalls(read(SableWriteShape.FILE)));
        assertEquals(List.of(), SableWriteShape.fileCalls(read(SableWriteShape.REGION)));
        assertTrue(SableWriteShape.ok());
    }

    @Test
    @DisplayName("one more file call anywhere in the class no longer matches")
    void anAddedFileCallIsNoticed() throws IOException {
        ClassNode node = read(SableWriteShape.FILE);
        MethodNode isEmpty = node.methods.stream().filter(m -> m.name.equals("isEmpty")).findFirst().orElseThrow();
        isEmpty.instructions.insert(new MethodInsnNode(Opcodes.INVOKEVIRTUAL,
            "java/nio/channels/FileChannel", "size", "()J", false));

        assertNotEquals(SableWriteShape.EXPECTED, SableWriteShape.fileCalls(node));
    }

    private static ClassNode read(String name) throws IOException {
        try (InputStream in = SableWriteShapeTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
            assertNotNull(in, name + " is not on the test classpath");
            return SableWriteShape.node(in);
        }
    }
}
