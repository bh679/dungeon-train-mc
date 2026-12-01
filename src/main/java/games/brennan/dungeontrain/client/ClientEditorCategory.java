package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.editor.EditorCategory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/**
 * Client copy of the editor's resident category ({@code EditorResidentCategoryPacket}). The Track Stage
 * Blocks creative tab is filled only while it is {@link EditorCategory#TRACKS}, so a change rebuilds the
 * creative tabs and the tab appears or disappears at once.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ClientEditorCategory {

    private static volatile String categoryId = "";

    private ClientEditorCategory() {}

    public static void set(String id) {
        String next = id == null ? "" : id;
        if (next.equals(categoryId)) return;
        boolean tracksBefore = onTracks();
        categoryId = next;
        if (tracksBefore != onTracks()) CreativeTabRefresh.rebuild();
    }

    /** True while the editor's resident category is Tracks &amp; Tunnels. */
    public static boolean onTracks() {
        return EditorCategory.TRACKS.id().equals(categoryId);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        categoryId = "";
    }
}
