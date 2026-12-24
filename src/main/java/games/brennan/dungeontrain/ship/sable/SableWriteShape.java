package games.brennan.dungeontrain.ship.sable;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Says whether the installed Sable touches its storage files exactly where DT expects.
 *
 * <p>Queued writes ({@link SableWrites}) are only safe if <i>every</i> other file operation waits for the
 * queue first. DT knows where those are in Sable 2.0.6. A Sable that added one somewhere else would read
 * or change a file with writes still waiting. So the queue is used only when the class's file calls match
 * {@link #EXPECTED} exactly; otherwise every write is made in place as before, and one line says so.
 * {@code SableWriteShapeTest} holds the Sable jar DT is built against to the same list.</p>
 */
public final class SableWriteShape {

    private static final Logger LOGGER = LoggerFactory.getLogger("DungeonTrain/SableSave");

    static final String FILE = "dev/ryanhcode/sable/sublevel/storage/region/SubLevelStorageFile";
    static final String REGION = "dev/ryanhcode/sable/sublevel/storage/region/SubLevelRegionFile";

    private static final String CHANNEL = "java/nio/channels/FileChannel";
    private static final String FILES = "java/nio/file/Files";

    /**
     * Every method of {@code SubLevelStorageFile} that calls {@code FileChannel} or {@code Files}, with
     * its calls in order. Each is either wrapped or waits for the queue at its head in
     * {@code mixin/SubLevelStorageFileAsyncWriteMixin}, or (the last four) works on a file of its own.
     */
    static final List<String> EXPECTED = List.of(
        "<init>(Ljava/nio/file/Path;Ljava/nio/file/Path;I)V: FileChannel.open Files.size FileChannel.read",
        "createExternalSubLevelInputStream(I)Ljava/io/InputStream;: Files.isRegularFile Files.newInputStream",
        "getSubLevelDataInputStream(I)Ljava/io/DataInputStream;: FileChannel.read",
        "writeHeader()V: FileChannel.write",
        "write(ILjava/nio/ByteBuffer;)V: FileChannel.write FileChannel.write Files.move Files.deleteIfExists",
        "writeToExternalFile(Ljava/nio/ByteBuffer;)Ljava/nio/file/Path;: "
            + "Files.createTempFile FileChannel.open FileChannel.write FileChannel.close FileChannel.close",
        "clear(I)V: Files.deleteIfExists",
        "padOrTruncateToFullSector()V: FileChannel.size FileChannel.truncate FileChannel.write",
        "close()V: FileChannel.force FileChannel.close FileChannel.close "
            + "FileChannel.force FileChannel.close FileChannel.close",
        "delete()V: FileChannel.close Files.deleteIfExists",
        "deleteExternalFiles()V: Files.isDirectory Files.list Files.deleteIfExists",
        "flush()V: FileChannel.force",
        "lambda$deleteExternalFiles$0(Ljava/nio/file/Path;)V: Files.deleteIfExists");

    private static volatile Boolean ok;

    private SableWriteShape() {}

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
            List<String> file = fileCalls(read(FILE));
            List<String> region = fileCalls(read(REGION));
            if (file.equals(EXPECTED) && region.isEmpty()) return true;
            LOGGER.warn("[DT-SableSave] this Sable's storage file is not the one DT knows; "
                + "train saves write on the server thread. Found: {} / region: {}", file, region);
        } catch (IOException | RuntimeException | LinkageError e) {
            LOGGER.warn("[DT-SableSave] could not read Sable's storage file class; "
                + "train saves write on the server thread", e);
        }
        return false;
    }

    private static ClassNode read(String name) throws IOException {
        try (InputStream in = SableWriteShape.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (in == null) throw new IOException(name + " not found");
            return node(in);
        }
    }

    static ClassNode node(InputStream classBytes) throws IOException {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }

    /** One line per method that calls {@code FileChannel} or {@code Files}: its name, then the calls in order. */
    static List<String> fileCalls(ClassNode node) {
        List<String> lines = new ArrayList<>();
        for (MethodNode method : node.methods) {
            StringBuilder calls = new StringBuilder();
            for (AbstractInsnNode insn : method.instructions) {
                if (!(insn instanceof MethodInsnNode call)) continue;
                if (call.owner.equals(CHANNEL)) calls.append(" FileChannel.").append(call.name);
                else if (call.owner.equals(FILES)) calls.append(" Files.").append(call.name);
            }
            if (!calls.isEmpty()) lines.add(method.name + method.desc + ":" + calls);
        }
        return lines;
    }
}
