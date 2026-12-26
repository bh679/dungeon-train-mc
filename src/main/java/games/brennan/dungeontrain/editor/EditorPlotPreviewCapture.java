package games.brennan.dungeontrain.editor;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.review.ReviewSession;
import games.brennan.dungeontrain.editor.review.ReviewSessions;
import games.brennan.dungeontrain.editor.review.ReviewShelf;
import games.brennan.dungeontrain.editor.workbench.WorkbenchStagingStore;
import games.brennan.dungeontrain.net.EditorPlotPreviewPacket;
import games.brennan.dungeontrain.net.StagePreviewPacket;
import games.brennan.dungeontrain.template.TemplateDecor;
import games.brennan.dungeontrain.train.CarriageSnapshotTemplate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Optional;

/**
 * The plot a player stands in, captured from the world for the editor screen's model — see
 * {@link games.brennan.dungeontrain.net.EditorPlotPreviewRequestPacket}.
 *
 * <p>The plot is found by {@link EditorPlotTransformer#resolve}, so it is exactly the region the
 * offset buttons just moved.</p>
 *
 * <p>A player in Review Builds stands in a test copy rather than a plot, so they get the build under review
 * instead, off the shelf it is kept on.</p>
 */
public final class EditorPlotPreviewCapture {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Permission the editor commands require. */
    private static final int PERMISSION_LEVEL = 2;

    private EditorPlotPreviewCapture() {}

    /** The reply for {@code player} — always an answer, "nothing" included. */
    public static EditorPlotPreviewPacket compose(ServerPlayer player) {
        if (!player.hasPermissions(PERMISSION_LEVEL)) return EditorPlotPreviewPacket.NONE;
        ServerLevel level = player.getServer().overworld();
        if (!EditorWorldLayout.isEditorWorld(level)) return EditorPlotPreviewPacket.NONE;
        ReviewSession review = ReviewSessions.get(player.getUUID());
        if (review != null) return composeReview(review.scene().standingId());
        EditorPlotTransformer.Region region = EditorPlotTransformer.resolve(player, level).orElse(null);
        if (region == null) return EditorPlotPreviewPacket.NONE;
        try {
            return packetOf(TemplateDecor.capture(level, region.origin(), region.size(), Blocks.AIR)
                .save(new CompoundTag()));
        } catch (RuntimeException | IOException e) {
            LOGGER.warn("[DungeonTrain] Live plot preview failed for {}: {}", region.name(), e.toString());
            return EditorPlotPreviewPacket.NONE;
        }
    }

    /** The saved build a review is standing in, whose id is {@code relayId}, or nothing between builds. */
    private static EditorPlotPreviewPacket composeReview(int relayId) {
        if (relayId <= 0) return EditorPlotPreviewPacket.NONE;
        try {
            Optional<CompoundTag> snapshot = WorkbenchStagingStore.readBlocks(ReviewShelf.idFor(relayId));
            return snapshot.isEmpty() ? EditorPlotPreviewPacket.NONE
                : packetOf(CarriageSnapshotTemplate.toTemplateTag(snapshot.get()));
        } catch (RuntimeException | IOException e) {
            LOGGER.warn("[DungeonTrain] Review preview failed for build {}: {}", relayId, e.toString());
            return EditorPlotPreviewPacket.NONE;
        }
    }

    /** {@code template} on the wire, or nothing when it is too big to send. */
    private static EditorPlotPreviewPacket packetOf(CompoundTag template) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.write(template, new DataOutputStream(out));   // uncompressed, as BuilderRelayPreview.decode reads
        byte[] bytes = out.toByteArray();
        return bytes.length > StagePreviewPacket.MAX_BYTES
            ? EditorPlotPreviewPacket.NONE : new EditorPlotPreviewPacket(true, bytes);
    }
}
