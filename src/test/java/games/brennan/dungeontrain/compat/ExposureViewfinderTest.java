package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exposure 1.9.21 changed the parameters of the methods that raise and lower a camera, which crashed
 * every player whose Exposure was newer than the one DT was built against. No DT class may call them.
 */
final class ExposureViewfinderTest {

    private static final String EXPOSURE = "io/github/mortuusars/exposure";
    private static final Set<String> CHANGED = Set.of("activate", "deactivate");

    @Test
    @DisplayName("No DT class calls Exposure's version-dependent activate/deactivate")
    void nothingCallsTheChangedMethods() throws Exception {
        Path classes = Path.of(DisposableCameraEvents.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        assertTrue(Files.isDirectory(classes), () -> "not a class folder: " + classes);
        List<Path> files;
        try (Stream<Path> walk = Files.walk(classes)) {
            files = walk.filter(file -> file.toString().endsWith(".class")).toList();
        }
        assertTrue(files.stream().anyMatch(file -> file.endsWith("PlayerMobPhotoGoal.class")), "scan missed DT's classes");

        List<String> calls = new ArrayList<>();
        for (Path file : files) {
            calls.addAll(changedCallsIn(file));
        }
        assertEquals(List.of(), calls, "use ExposureViewfinder.raise / lower instead");
    }

    private static List<String> changedCallsIn(Path file) throws IOException {
        List<String> found = new ArrayList<>();
        ClassReader reader = new ClassReader(Files.readAllBytes(file));
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String method, String desc, String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String callDesc, boolean isInterface) {
                        note(owner, name);
                    }

                    @Override
                    public void visitInvokeDynamicInsn(String name, String callDesc, Handle bootstrap, Object... args) {
                        for (Object arg : args) {
                            if (arg instanceof Handle handle) note(handle.getOwner(), handle.getName());
                        }
                    }

                    private void note(String owner, String name) {
                        if (owner.startsWith(EXPOSURE) && CHANGED.contains(name)) {
                            found.add(reader.getClassName() + "." + method + " calls " + owner + "." + name);
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found;
    }
}
