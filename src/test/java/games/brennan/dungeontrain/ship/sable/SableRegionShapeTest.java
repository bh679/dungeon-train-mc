package games.brennan.dungeontrain.ship.sable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Holds the Sable jar DT is built against to the list {@code mixin/SubLevelStorageEmptyRegionMixin} was
 * written for. If this fails after a Sable bump, make sure the mixin still sees every open of a region file,
 * then update {@link SableRegionShape#EXPECTED}. Until then players' chunk loads open empty files again.
 */
final class SableRegionShapeTest {

    @Test
    @DisplayName("the Sable DT is built against opens region files exactly where the mixin expects")
    void theBuiltAgainstSableMatches() throws IOException {
        assertEquals(SableRegionShape.EXPECTED, SableRegionShape.regionCalls(SableWriteShape.read(SableRegionShape.STORAGE)));
        assertTrue(SableRegionShape.ok());
    }

    @Test
    @DisplayName("a region file created anywhere else no longer matches")
    void anotherOpenIsNoticed() throws IOException {
        ClassNode node = SableWriteShape.read(SableRegionShape.STORAGE);
        MethodNode other = node.methods.stream().filter(m -> m.name.equals("getFolder")).findFirst().orElseThrow();
        other.instructions.insert(new TypeInsnNode(Opcodes.NEW, SableWriteShape.REGION));

        assertNotEquals(SableRegionShape.EXPECTED, SableRegionShape.regionCalls(node));
    }
}
