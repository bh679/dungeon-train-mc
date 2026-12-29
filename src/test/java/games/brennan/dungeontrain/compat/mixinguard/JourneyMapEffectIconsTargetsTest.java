package games.brennan.dungeontrain.compat.mixinguard;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static games.brennan.dungeontrain.compat.mixinguard.MixinTargetRequirement.field;
import static games.brennan.dungeontrain.compat.mixinguard.MixinTargetRequirement.method;
import static games.brennan.dungeontrain.compat.mixinguard.MixinTargetRequirement.staticField;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins {@code JmEffectIconsMixin} to the JourneyMap build DT compiles against. The hook is {@code require = 0}
 * and swallows errors, so a JourneyMap update that moves something would silently put the effect icons back off
 * the screen; here it fails instead, naming what moved. Same jar source as {@link PositionReadoutTargetsTest}.
 */
class JourneyMapEffectIconsTargetsTest {

    private static final String BOOL_FIELD = "Ljourneymap/common/properties/config/BooleanField;";
    private static final String INT_FIELD = "Ljourneymap/common/properties/config/IntegerField;";

    /** Class → what the hook needs there. */
    private static final Map<String, List<MixinTargetRequirement>> TARGETS = Map.of(
        "journeymap.client.ui.minimap.Effect", List.of(
            method("getPotionEffectsLocation", "()Lnet/minecraft/world/phys/Vec2;")),
        "journeymap.client.JourneymapClient", List.of(
            method("getActiveMiniMapProperties", "()Ljourneymap/client/properties/MiniMapProperties;")),
        "journeymap.client.properties.MiniMapProperties", List.of(
            field("effectTranslateX", INT_FIELD),
            field("effectTranslateY", INT_FIELD),
            field("effectVertical", BOOL_FIELD),
            field("effectReversed", BOOL_FIELD)),
        "journeymap.client.ui.UIManager", List.of(
            staticField("INSTANCE", "Ljourneymap/client/ui/UIManager;"),
            method("getMiniMap", "()Ljourneymap/client/ui/minimap/MiniMap;")),
        "journeymap.client.ui.minimap.MiniMap", List.of(
            method("getDisplayVars", "()Ljourneymap/client/ui/minimap/DisplayVars;")),
        "journeymap.client.ui.minimap.DisplayVars", List.of(
            field("textureX", "I"), field("textureY", "I"),
            field("minimapWidth", "I"), field("minimapHeight", "I")));

    @Test
    @DisplayName("every target the effect-icon hook uses is where the pinned JourneyMap build has it")
    void pinnedJourneyMapHasEveryTarget() throws IOException {
        List<String> misses = new ArrayList<>();
        for (Map.Entry<String, List<MixinTargetRequirement>> e : TARGETS.entrySet()) {
            ClassNode node = readClass(e.getKey());
            if (node == null) {
                misses.add(e.getKey() + " (class not in any pinned jar)");
                continue;
            }
            MixinTargetCheck.missing(node, e.getValue()).forEach(m -> misses.add(e.getKey() + ": " + m));
        }
        assertTrue(misses.isEmpty(), "JourneyMap no longer matches the effect-icon hook:\n  "
            + String.join("\n  ", misses));
    }

    private static ClassNode readClass(String className) throws IOException {
        String entry = className.replace('.', '/') + ".class";
        String jars = System.getProperty("dungeontrain.test.readoutModJars", "");
        for (String path : jars.split(File.pathSeparator)) {
            if (path.isBlank()) continue;
            try (ZipFile zip = new ZipFile(path)) {
                ZipEntry e = zip.getEntry(entry);
                if (e == null) continue;
                try (InputStream in = zip.getInputStream(e)) {
                    ClassNode node = new ClassNode();
                    new ClassReader(in).accept(node, 0);
                    return node;
                }
            }
        }
        return null;
    }
}
