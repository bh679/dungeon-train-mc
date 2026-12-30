package games.brennan.dungeontrain.builder.relay;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.builder.BuilderPhotoPaths;
import games.brennan.dungeontrain.builder.relay.BuilderRelayDownload.Outcome;
import games.brennan.dungeontrain.builder.relay.BuilderRelayDownload.PrefabAnswer;
import games.brennan.dungeontrain.builder.relay.BuilderRelayDownload.Result;
import games.brennan.dungeontrain.editor.CarriagePartEditor;
import games.brennan.dungeontrain.editor.EditorAuthority;
import games.brennan.dungeontrain.editor.EditorCategory;
import games.brennan.dungeontrain.editor.EditorStampedCategoryState;
import games.brennan.dungeontrain.editor.RelayTemplates;
import games.brennan.dungeontrain.editor.TemplateCells;
import games.brennan.dungeontrain.editor.TemplateLootPrefabs;
import games.brennan.dungeontrain.editor.TemplateSidecars;
import games.brennan.dungeontrain.net.PrefabRegistrySyncPacket;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import games.brennan.dungeontrain.template.Template;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriageStampGuard;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Swaps a relay build that is already in this editor for another version of itself.
 *
 * <p>Narrower than a {@link BuilderRelayInstall.Resolution#REPLACE}, which is a fresh install over a name:
 * only the blocks, block variants and chest contents change. The template keeps its local name, parent,
 * weight, level gate, room settings, stage links and byline, because those are choices made here.</p>
 *
 * <p>The relay records blocks and entities per version and everything else only as it is now. An old
 * version therefore wears the newest variants and chest contents, less the variant cells that no longer
 * match its blocks ({@link games.brennan.dungeontrain.editor.VariantCellFit}). Reloading the newest
 * version brings every cell back.</p>
 *
 * <p>Old versions come from the relay's admin history, so a release build can only reload the newest.</p>
 */
public final class BuilderRelayReload {

    private static final Logger LOGGER = LogUtils.getLogger();

    private BuilderRelayReload() {}

    /**
     * Reload build {@code relayId} over local template {@code localId}.
     *
     * @param seq       the recorded version to load, or 0 for the build as it is now
     * @param overwrite the player has already agreed to lose changes made here
     */
    public static CompletableFuture<Result> reload(ServerPlayer player, ServerLevel level, int relayId,
                                                   String localId, String ownerUuid, boolean live, int seq,
                                                   boolean overwrite, PrefabAnswer prefabs) {
        if (!EditorAuthority.canManage(player)) return BuilderRelayDownload.refused(player, relayId);
        return BuilderRelayDownload.fetch(player, level, relayId, ownerUuid, live).thenCompose(fetched -> {
            if (fetched.failed()) return CompletableFuture.completedFuture(Result.of(fetched.failure()));
            if (seq <= 0) {
                return BuilderRelayDownload.onServer(level,
                    () -> replace(level, fetched.build(), null, localId, overwrite, prefabs));
            }
            return BuilderRelayHistory.frame(player, level, relayId, seq, live).thenCompose(frame -> {
                if (frame == null) {
                    LOGGER.info("[DungeonTrain] Builder relay reload: id={} seq={} not fetched", relayId, seq);
                    return CompletableFuture.completedFuture(Result.of(Outcome.UNAVAILABLE));
                }
                return BuilderRelayDownload.onServer(level,
                    () -> replace(level, fetched.build(), frame, localId, overwrite, prefabs));
            });
        });
    }

    /** Everything that can say no comes before the first write. */
    private static Result replace(ServerLevel level, SharedCarriageClient.BuildFetch build,
                                  SharedCarriageClient.HistoryFrame frame, String localId, boolean overwrite,
                                  PrefabAnswer prefabs) {
        BuilderPhotoPaths.Kind kind = BuilderRelayKinds.kindOf(build.kind());
        if (kind == null) return Result.of(Outcome.UNSUPPORTED);
        String sub = build.subKind();
        String id = localId == null ? "" : localId.trim();
        if (!BuilderRelayInstall.canReload(kind, id, sub)) {
            LOGGER.warn("[DungeonTrain] Builder relay reload: no local {} '{}' to put id={} into",
                kind.id(), id, build.id());
            return Result.of(Outcome.FAILED);
        }

        StructureTemplate template;
        try {
            template = frame == null ? BuilderRelayPreview.templateOf(level, build)
                : BuilderRelayPreview.templateOf(level.registryAccess().lookupOrThrow(Registries.BLOCK), frame, kind);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Builder relay reload: id={} seq={} would not convert: {}",
                build.id(), frame == null ? 0 : frame.seq(), t.toString());
            return Result.of(Outcome.FAILED);
        }

        if (!overwrite && (BuilderRelayDownload.hasUnsavedEdits(level, kind, sub, id)
                || LocalCopyMarks.maybeChanged(kind, sub, id))) {
            return new Result(Outcome.UNSAVED_EDITS, kind, id, sub);
        }
        if (!prefabs.resolved()) {
            List<TemplateLootPrefabs.Conflict> conflicts = TemplateLootPrefabs.conflicts(build.lootPrefabs());
            if (!conflicts.isEmpty()) return Result.askingAbout(kind, id, sub, conflicts);
        }

        // Read before the write: a document that will not parse must not leave new blocks under old variants.
        TemplateSidecars.Authored authored;
        try {
            authored = TemplateSidecars.authoredFor(kind, sub, id, build.sidecars(),
                frame == null ? null : TemplateCells.of(template));
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] Builder relay reload: id={} has variants that would not read: {}",
                build.id(), e.toString());
            return Result.of(Outcome.FAILED);
        }
        try {
            if (BuilderRelayInstall.replaceBlocks(kind, id, sub, template) != BuilderRelayInstall.Outcome.INSTALLED) {
                return Result.of(Outcome.FAILED);
            }
            TemplateSidecars.writeAuthored(kind, sub, id, authored);
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] Builder relay reload: could not write {} '{}'", kind.id(), id, e);
            return Result.of(Outcome.FAILED);
        }
        List<String> written = TemplateLootPrefabs.install(build.lootPrefabs(), prefabs.overwrite(), prefabs.renames());
        TemplateLootPrefabs.relink(kind, sub, id, prefabs.renames(), written);
        if (!written.isEmpty()) {
            PacketDistributor.sendToAllPlayers(PrefabRegistrySyncPacket.fromRegistries());
        }
        LocalCopyMarks.mark(kind, sub, id);
        restampIfStanding(level, kind, sub, id);
        LOGGER.info("[DungeonTrain] Builder relay reload: {} '{}' is now id={} {} ({} variant cells left out)",
            kind.id(), id, build.id(), frame == null ? "newest" : "seq " + frame.seq(), authored.droppedVariants());
        return new Result(Outcome.INSTALLED, kind, id, sub);
    }

    /**
     * Put the new blocks on the editor plot when its category is the one standing in the world. Any other
     * category stamps from the files just written when it is next entered.
     */
    private static void restampIfStanding(ServerLevel level, BuilderPhotoPaths.Kind kind, String sub, String id) {
        String categoryId = BuilderRelayKinds.categoryIdFor(kind, sub);
        // A building restamps its own plot as it is written.
        if (categoryId == null || kind == BuilderPhotoPaths.Kind.BUILDING) return;
        if (!EditorCategory.fromId(categoryId).map(EditorStampedCategoryState::isActive).orElse(false)) return;
        Template model = RelayTemplates.resolve(kind, sub, id).orElse(null);
        if (model == null) return;
        ServerLevel overworld = level.getServer().overworld();
        CarriageDims dims = DungeonTrainWorldData.get(overworld).dims();
        try {
            CarriageStampGuard.run(() -> {
                if (model instanceof Template.Part part) {
                    CarriagePartEditor.stampPlot(overworld, part.partKind(), part.name(), dims);
                } else {
                    model.resetEditorPlot(overworld, dims);
                }
            });
        } catch (Throwable t) {
            // The files are right and the next entry stamps from them, so the reload still happened.
            LOGGER.error("[DungeonTrain] Builder relay reload: '{}' was replaced but its plot would not restamp", id, t);
        }
    }
}
