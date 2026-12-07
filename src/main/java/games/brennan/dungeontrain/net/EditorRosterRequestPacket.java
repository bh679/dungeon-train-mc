package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.editor.EditorCategory;
import games.brennan.dungeontrain.editor.EditorRoster;
import games.brennan.dungeontrain.editor.EditorStampedCategoryState;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client → server: the inventory-style editor screen wants the full template roster.
 *
 * <p>Empty payload; the server replies to {@link IPayloadContext#player()} with an
 * {@link EditorRosterPacket}. OP-only, matching the editor commands the screen goes on to
 * send — a non-OP request is silently dropped.</p>
 */
public record EditorRosterRequestPacket() implements CustomPacketPayload {

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    /** Matches {@code EditorCommand.requiresPermissions}. */
    private static final int PERMISSION_LEVEL = 2;

    public static final Type<EditorRosterRequestPacket> TYPE =
        new Type<>(ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "editor_roster_request"));

    public static final StreamCodec<FriendlyByteBuf, EditorRosterRequestPacket> STREAM_CODEC =
        StreamCodec.unit(new EditorRosterRequestPacket());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(EditorRosterRequestPacket packet, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (!player.hasPermissions(PERMISSION_LEVEL)) return;
            sendRoster(player);
        });
    }

    /** Build the roster and send it to {@code player} — on request, or after a command changed what it shows. */
    public static void sendRoster(ServerPlayer player) {
        String stamped = EditorStampedCategoryState.current().map(EditorCategory::id).orElse("");
        CarriageDims dims = DungeonTrainWorldData.get(player.server.overworld()).dims();
        long started = System.nanoTime();
        java.util.List<EditorRosterPacket.Group> groups = EditorRoster.all(player.serverLevel().getServer().overworld());
        if (LOGGER.isDebugEnabled()) {
            int rows = groups.stream().mapToInt(g -> g.entries().size()).sum();
            LOGGER.debug("[editor.timing] roster {} groups / {} rows built in {} ms",
                groups.size(), rows, (System.nanoTime() - started) / 1_000_000);
        }
        java.util.List<EditorRosterPacket.StageEntry> stages =
            EditorRoster.stages(player.serverLevel().getServer().overworld());
        DungeonTrainNet.sendTo(player, new EditorRosterPacket(groups, stamped,
            new EditorRosterPacket.TrainSize(dims.length(), dims.width(), dims.height()), stages,
            games.brennan.dungeontrain.tunnel.TunnelGroupEditing.snapshot(), layoutSnapshot(),
            games.brennan.dungeontrain.building.BuildingCategories.settings()));
    }

    private static EditorRosterPacket.Layout layoutSnapshot() {
        games.brennan.dungeontrain.train.LayoutWeights w = games.brennan.dungeontrain.train.LayoutWeights.current();
        return new EditorRosterPacket.Layout(w.rooms(), w.halves(), w.group());
    }
}
