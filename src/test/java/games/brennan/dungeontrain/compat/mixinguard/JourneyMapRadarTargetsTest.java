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
import static games.brennan.dungeontrain.compat.mixinguard.MixinTargetRequirement.invokes;
import static games.brennan.dungeontrain.compat.mixinguard.MixinTargetRequirement.method;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the JourneyMap entity radar lock ({@code JmPropertiesManagerMixin}, {@code JmServerAdminSaveMixin},
 * {@code JmServerOptionsSaveMixin}, {@code compat.journeymap.JourneyMapRadarLock}) to the JourneyMap build
 * DT compiles against. Every hook is {@code require = 0}, so a JourneyMap update that moves one would
 * silently let the radar back on; here it fails instead, naming what moved. Same jar source as
 * {@link PositionReadoutTargetsTest}.
 */
class JourneyMapRadarTargetsTest {

    private static final String ENUM_FIELD = "Ljourneymap/common/properties/config/EnumField;";
    private static final String BOOL_FIELD = "Ljourneymap/common/properties/config/BooleanField;";

    /** Class → what the lock needs there. */
    private static final Map<String, List<MixinTargetRequirement>> TARGETS = Map.of(
        "journeymap.common.properties.PropertiesManager", List.of(
            method("loadConfigs", "()V"),
            invokes("reloadConfigs", "journeymap/common/properties/PropertiesManager", "loadConfigs", "()V")),
        "journeymap.common.network.handler.PacketHandler", List.of(
            method("onServerAdminSave", "(Lnet/minecraft/server/level/ServerPlayer;Ljava/lang/Integer;"
                + "Ljava/lang/String;Ljava/lang/String;)V"),
            // the json argument is the one JourneyMap loads the settings from
            invokes("onServerAdminSave", "journeymap/common/properties/GlobalProperties", "load",
                "(Ljava/lang/String;Z)Ljourneymap/common/properties/PropertiesBase;")),
        "journeymap.client.ui.option.ServerOptionsManager", List.of(
            method("save", "()V"),
            field("globalProperties", "Ljourneymap/common/properties/GlobalProperties;"),
            field("defaultDimensionProperties", "Ljourneymap/common/properties/DefaultDimensionProperties;"),
            field("dimensionPropertyMap", "Ljava/util/Map;")),
        "journeymap.common.properties.PermissionProperties", List.of(
            field("radarEnabled", ENUM_FIELD)),
        "journeymap.common.properties.GlobalProperties", List.of(
            field("worldPlayerRadar", ENUM_FIELD)),
        "journeymap.common.properties.DimensionProperties", List.of(
            field("enabled", BOOL_FIELD)),
        "journeymap.common.properties.DefaultDimensionProperties", List.of(
            field("enabled", BOOL_FIELD)),
        "journeymap.common.util.PermissionsManager", List.of(
            method("canServerAdmin", "(Lnet/minecraft/server/level/ServerPlayer;)Z")));

    @Test
    @DisplayName("every radar-lock target is where the pinned JourneyMap build has it")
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
        assertTrue(misses.isEmpty(), "JourneyMap no longer matches the entity radar lock:\n  "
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
