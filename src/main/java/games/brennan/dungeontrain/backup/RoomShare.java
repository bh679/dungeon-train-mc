package games.brennan.dungeontrain.backup;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.client.TributeRoomShareClient;
import games.brennan.dungeontrain.portal.tribute.TributeRecap;
import games.brennan.dungeontrain.portal.tribute.TributeRoomBlob;
import net.minecraft.core.RegistryAccess;
import net.neoforged.fml.loading.FMLEnvironment;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Base64;

/**
 * What a tribute room's upload says for the copy other players may meet (relay {@code tribute-rooms.js}, which builds it):
 * {@code share}, the owner's own switch, and {@code recap}, their last death in a form any install can read.
 *
 * <p>Only from the owner's own game. A server can't prove whose room it sends, so the relay never shows those.</p>
 */
final class RoomShare {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The last world's registries: a room is often sent just after its world closed. */
    @Nullable
    private static volatile RegistryAccess registries;

    private RoomShare() {}

    static void worldStarted(RegistryAccess access) {
        registries = access;
    }

    static void add(JsonObject body, @Nullable TributeRoomBlob room, boolean hosted) {
        if (hosted || room == null) return;
        if (FMLEnvironment.dist != null && FMLEnvironment.dist.isClient()) body.addProperty("share", TributeRoomShareClient.isOn());
        RegistryAccess access = registries;
        if (access == null || !room.hasReport()) return;
        try {
            byte[] recap = TributeRecap.fromReport(room.report(), access);
            if (recap != null) body.addProperty("recap", Base64.getEncoder().encodeToString(recap));
        } catch (RuntimeException e) {
            // The backup itself matters more than the TV in somebody else's world.
            LOGGER.warn("[DungeonTrain] Tribute room sent without its last death: {}", e.toString());
        }
    }
}
