package games.brennan.dungeontrain.ship.sable;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Says whether the installed Sable opens region files only where {@code mixin/SubLevelStorageEmptyRegionMixin}
 * is watching. {@link SableRegionIndex} may call a region empty only if it sees every open, so a Sable that
 * opens one anywhere else gets no index at all. {@code SableRegionShapeTest} holds the Sable jar DT is
 * built against to the same list.
 */
public final class SableRegionShape {

    private static final Logger LOGGER = LoggerFactory.getLogger("DungeonTrain/SableSave");

    static final String STORAGE = "dev/ryanhcode/sable/sublevel/storage/serialization/SubLevelStorage";

    private static final String GET_REGION_FILE =
        "getRegionFile(Lnet/minecraft/world/level/ChunkPos;)Ldev/ryanhcode/sable/sublevel/storage/region/SubLevelRegionFile;";

    /** In class order: who creates a region file object, who asks for one, and what the prune asks of it. */
    static final List<String> EXPECTED = List.of(
        GET_REGION_FILE + ": isEmpty delete close new",
        "attemptLoadHoldingChunk(Lnet/minecraft/world/level/ChunkPos;)"
            + "Ldev/ryanhcode/sable/sublevel/storage/holding/SubLevelHoldingChunk;: getRegionFile read",
        "attemptSaveHoldingChunk(Lnet/minecraft/world/level/ChunkPos;"
            + "Ldev/ryanhcode/sable/sublevel/storage/holding/SubLevelHoldingChunk;)V: getRegionFile trySave",
        "attemptRemoveHoldingChunk(Lnet/minecraft/world/level/ChunkPos;)V: getRegionFile tryRemove",
        "close()V: close",
        "pruneCache()V: isEmpty delete close",
        "flush()V: flush");

    private static volatile Boolean ok;

    private SableRegionShape() {}

    /** True when the Sable that is loaded matches; worked out once. */
    public static boolean ok() {
        Boolean known = ok;
        if (known != null) return known;
        boolean matches = check();
        ok = matches;
        return matches;
    }

    private static boolean check() {
        try {
            List<String> found = regionCalls(SableWriteShape.read(STORAGE));
            // The file class too: its header size and what "empty" means are part of the rule.
            if (found.equals(EXPECTED) && SableWriteShape.ok()) return true;
            LOGGER.warn("[DT-SableSave] this Sable's storage is not the one DT knows; "
                + "every chunk load opens its train file. Found: {}", found);
        } catch (IOException | RuntimeException | LinkageError e) {
            LOGGER.warn("[DT-SableSave] could not read Sable's storage class; "
                + "every chunk load opens its train file", e);
        }
        return false;
    }

    /** One line per method that touches a region file: its name, then what it does in order. */
    static List<String> regionCalls(ClassNode node) {
        List<String> lines = new ArrayList<>();
        for (MethodNode method : node.methods) {
            StringBuilder calls = new StringBuilder();
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.NEW
                    && type.desc.equals(SableWriteShape.REGION)) {
                    calls.append(" new");
                } else if (insn instanceof MethodInsnNode call && !call.name.equals("<init>")
                    && (call.owner.equals(SableWriteShape.REGION) || call.name.equals("getRegionFile"))) {
                    calls.append(' ').append(call.name);
                }
            }
            if (!calls.isEmpty()) lines.add(method.name + method.desc + ":" + calls);
        }
        return lines;
    }
}
