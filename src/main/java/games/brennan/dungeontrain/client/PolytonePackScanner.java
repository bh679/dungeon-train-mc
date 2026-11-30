package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.PolytonePackIntegrity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Lists the resources Polytone reads after every client resource reload and hands them to
 * {@link PolytonePackIntegrity#offending}. Registered only when Polytone is installed; without it
 * those files do nothing and nothing is scanned.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class PolytonePackScanner {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Text files bigger than this are read as "can't tell" (fails closed) rather than loaded whole. */
    private static final int MAX_TEXT_BYTES = 1 << 20;

    private PolytonePackScanner() {}

    @SubscribeEvent
    public static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        if (!ModList.get().isLoaded(PolytonePackIntegrity.MOD_ID)) return;
        event.registerReloadListener((ResourceManagerReloadListener) PolytonePackScanner::scan);
    }

    static void scan(ResourceManager manager) {
        try {
            List<PolytonePackIntegrity.Entry> entries = new ArrayList<>();
            for (String root : PolytonePackIntegrity.ROOTS) {
                for (Map.Entry<ResourceLocation, Resource> e : manager.listResources(root, id -> true).entrySet()) {
                    String location = e.getKey().toString();
                    entries.add(new PolytonePackIntegrity.Entry(location, e.getValue().sourcePackId(),
                        isText(location) ? read(e.getValue()) : null));
                }
            }
            List<String> found = PolytonePackIntegrity.offending(entries);
            PolytonePackIntegrity.setFindings(found);
            if (!found.isEmpty()) {
                LOGGER.info("[DungeonTrain] Polytone resources that change brightness or fog: {}", String.join(", ", found));
            }
        } catch (RuntimeException ex) {
            // Fail closed: a scan that broke can't vouch for the packs.
            LOGGER.warn("[DungeonTrain] Could not check Polytone resources", ex);
            PolytonePackIntegrity.setFindings(List.of("(Polytone resources could not be checked)"));
        }
    }

    private static boolean isText(String location) {
        return location.endsWith(".json") || location.endsWith(".properties");
    }

    private static String read(Resource resource) {
        try (InputStream in = resource.open()) {
            byte[] bytes = in.readNBytes(MAX_TEXT_BYTES + 1);
            return bytes.length > MAX_TEXT_BYTES ? null : new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return null;
        }
    }
}
