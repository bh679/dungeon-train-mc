package games.brennan.dungeontrain.client.modcheck;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.ModFileFingerprint;
import games.brennan.dungeontrain.cheat.ModIds;
import games.brennan.dungeontrain.cheat.UnapprovedModIntegrity;
import games.brennan.dungeontrain.compat.DtModVerifyBridge;
import games.brennan.dungeontrain.net.ClientModReportPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * Tells a remote server what this game has installed as the player joins it, so the server can
 * judge this player's own mods ({@code cheat.ClientModIntegrity}). In singleplayer and for a LAN
 * host the server already shares this JVM and reads the list itself, so nothing is sent.
 *
 * <p>The id list is sent at once. The file list needs the hash scan, which normally finished at the
 * title screen; if it has not, a first report goes without it and a second follows when it lands.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ClientModReporter {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Dev builds only: {@code -Ddungeontrain.modReport=false} sends nothing, to test a silent client. */
    private static final String SWITCH = "dungeontrain.modReport";
    /** Dev builds only: extra mod ids to claim, comma separated, to test a flagged client. */
    private static final String EXTRA = "dungeontrain.modReport.extra";

    private ClientModReporter() {}

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.hasSingleplayerServer()) return;
        if (DungeonTrain.isDevBuild() && "false".equalsIgnoreCase(System.getProperty(SWITCH))) {
            LOGGER.info("[DungeonTrain] Mod report switched off for this launch.");
            return;
        }
        try {
            DtModVerifyBridge.scan(UnapprovedModIntegrity.EXEMPT_IDS);
            boolean done = !DtModVerifyBridge.isPresent() || DtModVerifyBridge.isDone();
            send(done);
            if (done) return;
            var connection = event.getConnection();
            DtModVerifyBridge.onScanDone(() -> mc.execute(() -> {
                if (mc.getConnection() != null && mc.getConnection().getConnection() == connection) send(true);
            }));
        } catch (RuntimeException e) {
            // Never a reason to fail a join: the server treats silence as unchecked.
            LOGGER.warn("[DungeonTrain] Could not send the mod report: {}", e.toString());
        }
    }

    private static void send(boolean scanned) {
        List<ClientModReportPacket.Mod> mods = new ArrayList<>();
        for (var info : ModList.get().getMods()) {
            mods.add(new ClientModReportPacket.Mod(info.getModId(), info.getVersion().toString()));
        }
        if (DungeonTrain.isDevBuild()) {
            for (String id : System.getProperty(EXTRA, "").split(",")) {
                if (ModIds.isValid(id)) mods.add(new ClientModReportPacket.Mod(ModIds.normalise(id), "test"));
            }
        }
        List<ClientModReportPacket.File> files = new ArrayList<>();
        if (scanned && DtModVerifyBridge.isPresent()) {
            for (ModFileFingerprint f : DtModVerifyBridge.current(0)) {
                if (f.sha1() == null) continue;
                files.add(new ClientModReportPacket.File(f.fileName(), f.size(), f.sha1(),
                    f.carrierSha1() == null ? "" : f.carrierSha1(), f.modIds()));
            }
        }
        List<ClientModReportPacket> parts = parts(scanned, mods, files);
        for (ClientModReportPacket part : parts) DungeonTrainNet.sendToServer(part);
        LOGGER.info("[DungeonTrain] Sent the server this game's mod list: {} mods, {} files, {} part(s).",
            mods.size(), files.size(), parts.size());
    }

    /** Pure: cut one report into parts that each fit a client-to-server payload. Never empty. */
    static List<ClientModReportPacket> parts(boolean scanned, List<ClientModReportPacket.Mod> mods,
                                             List<ClientModReportPacket.File> files) {
        List<ClientModReportPacket> out = new ArrayList<>();
        int m = 0;
        int f = 0;
        do {
            int mEnd = Math.min(mods.size(), m + ClientModReportPacket.MAX_MODS_PER_PART);
            // A part carries mods or files, not both, so its size stays well under the cap.
            int fEnd = mEnd > m ? f : Math.min(files.size(), f + ClientModReportPacket.MAX_FILES_PER_PART);
            boolean last = mEnd == mods.size() && fEnd == files.size();
            out.add(new ClientModReportPacket(out.isEmpty(), last, scanned,
                List.copyOf(mods.subList(m, mEnd)), List.copyOf(files.subList(f, fEnd))));
            m = mEnd;
            f = fEnd;
        } while (m < mods.size() || f < files.size());
        return out;
    }
}
