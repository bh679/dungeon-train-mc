package games.brennan.dungeontrain.builder.relay;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.builder.BuilderPhotoPaths;
import games.brennan.dungeontrain.building.BuildingMeta;
import games.brennan.dungeontrain.building.BuildingRegistry;
import games.brennan.dungeontrain.building.BuildingSizes;
import games.brennan.dungeontrain.building.BuildingStore;
import games.brennan.dungeontrain.building.BuildingWorldgen;
import games.brennan.dungeontrain.building.Buildings;
import games.brennan.dungeontrain.editor.BlockVariantPlot;
import games.brennan.dungeontrain.editor.BuildingEditor;
import games.brennan.dungeontrain.editor.CarriageContentsStore;
import games.brennan.dungeontrain.editor.ContainerContentsStore;
import games.brennan.dungeontrain.editor.EditorCategory;
import games.brennan.dungeontrain.editor.EditorStampedCategoryState;
import games.brennan.dungeontrain.editor.WholeVariantBlocks;
import games.brennan.dungeontrain.train.WholeKind;
import games.brennan.dungeontrain.editor.CarriageContentsVariantBlocks;
import games.brennan.dungeontrain.editor.CarriageGroupTemplateStore;
import games.brennan.dungeontrain.editor.CarriagePartRegistry;
import games.brennan.dungeontrain.editor.CarriagePartTemplateStore;
import games.brennan.dungeontrain.editor.CarriageTemplateStore;
import games.brennan.dungeontrain.editor.CarriageVariantBlocks;
import games.brennan.dungeontrain.editor.PortalRoomTemplateStore;
import games.brennan.dungeontrain.editor.StageStore;
import games.brennan.dungeontrain.editor.TemplateSidecars;
import games.brennan.dungeontrain.editor.WholeCarriageTemplateStore;
import games.brennan.dungeontrain.portal.PortalRoomSizes;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantRegistry;
import games.brennan.dungeontrain.track.variant.TrackVariantStore;
import games.brennan.dungeontrain.train.CarriageContents;
import games.brennan.dungeontrain.train.CarriageContentsRegistry;
import games.brennan.dungeontrain.train.CarriageContentsWeights;
import games.brennan.dungeontrain.train.CarriageGroup;
import games.brennan.dungeontrain.train.CarriageGroupRegistry;
import games.brennan.dungeontrain.train.CarriagePartKind;
import games.brennan.dungeontrain.train.CarriageVariant;
import games.brennan.dungeontrain.train.CarriageVariantRegistry;
import games.brennan.dungeontrain.train.CarriageWeights;
import games.brennan.dungeontrain.train.WholeCarriage;
import games.brennan.dungeontrain.train.WholeCarriageRegistry;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Writes a template downloaded from the relay into this install's own library, so the editors can
 * open it like anything else.
 *
 * <p>The mirror of {@code BuilderSave}'s save arms with the world capture taken out. Each arm here
 * does what its counterpart there does once the blocks are in hand — write the file, then register
 * the id — and deliberately in that order, so a reload landing between the two never leaves a
 * registered id with nothing on disk. Keeping the two shapes side by side is the point: a downloaded
 * build must land in exactly the store a locally-saved one would, or it is filed where nothing
 * looks.</p>
 *
 * <p><b>Volumes are already right.</b> Each kind uploads the volume its own store keeps — a room
 * uploads its interior, a part its kind's footprint (see {@code EditorRelayWrite.capturedOrigin}) —
 * so there is no re-cropping to do here, only the choice of store. That choice is the whole risk in
 * this class, which is why {@link BuilderRelayKinds#kindOf} states it once.</p>
 *
 * <p><b>The sidecars come back too.</b> A build's {@code .variants.json}, part assignments,
 * contents-allow list, copies variant, container links and {@code weights.json} entry ride along in
 * their own relay field and are written by {@link TemplateSidecars#apply} once the template itself is
 * on disk — that ordering deliberately, so an interruption never leaves sidecars beside a template
 * that is not there. Loot prefabs and contents-pool definitions are the exception and stay behind:
 * they are library objects shared by every template, and installing one build must not overwrite an
 * unrelated local prefab. An empty document — an older build, or an older relay — changes nothing,
 * which is what leaves this install's own sidecars alone rather than resetting them.</p>
 */
public final class BuilderRelayInstall {

    private static final Logger LOGGER = LogUtils.getLogger();

    private BuilderRelayInstall() {}

    /**
     * What became of an install.
     *
     * <p>{@link #ALREADY_HERE} is not a failure and not a silent success: this install has <b>saved</b>
     * a template of that kind under that name, and overwriting it is the one outcome here that can
     * destroy work — the local copy may be newer than the relay's, or a different build that merely
     * shares a name. The player is told instead. The case the download exists for (a world that has
     * never saved the build) never reaches it, and a name the jar merely ships stops the player's own
     * build only when the build is somebody else's — see {@link #taken}.</p>
     */
    public enum Outcome { INSTALLED, ALREADY_HERE, NAME_TAKEN, UNSUPPORTED, FAILED }

    /**
     * How to deal with a name this install already uses.
     *
     * <p>{@link #AS_IS} is what a first press means: stop and say so, because overwriting is the one
     * outcome here that can destroy work. The other three are the player's answers to that, and they
     * differ in more than which file moves — see {@code BuilderRelayDownload} on what each does to
     * the build's link back to its relay row.</p>
     */
    public enum Resolution {
        /** Refuse on a collision. */
        AS_IS,
        /** Overwrite the local template with the downloaded one. */
        REPLACE,
        /** Move the local template out of the way, then install under the original name. */
        RENAME_EXISTING,
        /** Install the downloaded build under a different name, leaving the local one alone. */
        LOAD_AS_NEW,
        /**
         * Swap the copy already here for a chosen version, keeping everything set on it locally. Never
         * reaches {@link #install}: {@link BuilderRelayReload} answers it.
         */
        RELOAD
    }

    /**
     * Whether there is a template here for a reload to go into. A carriage that exists only in the Whole
     * pool is not one: it lives in another store, under another plot.
     */
    static boolean canReload(BuilderPhotoPaths.Kind kind, String id, String subKind) {
        if (kind == null || id == null || id.isEmpty() || id.contains("/") || id.contains("\\") || id.contains("..")) {
            return false;
        }
        if (bundled(kind, id, subKind)) return kind != BuilderPhotoPaths.Kind.LOST_CITY;
        if (kind == BuilderPhotoPaths.Kind.CARRIAGE) {
            return CarriageVariantRegistry.find(id).map(CarriageTemplateStore::exists).orElse(false);
        }
        return occupied(kind, id, subKind);
    }

    /** Write {@code template} over the local copy of {@code id} and touch nothing else about it. */
    static Outcome replaceBlocks(BuilderPhotoPaths.Kind kind, String id, String subKind,
                                 StructureTemplate template) throws IOException {
        return switch (kind) {
            case CARRIAGE -> {
                CarriageVariant variant = CarriageVariantRegistry.find(id).orElse(null);
                if (variant == null) yield Outcome.FAILED;
                CarriageTemplateStore.save(variant, template);
                // A loaded carriage is written to both stores, so a swap that left one behind would split them.
                WholeCarriage whole = WholeCarriage.of(id);
                if (WholeCarriageTemplateStore.exists(whole)) WholeCarriageTemplateStore.save(whole, template);
                yield Outcome.INSTALLED;
            }
            case CARRIAGE_GROUP -> installGroup(id, template);
            case CONTENTS -> installContents(id, template);
            case PART -> installPart(id, subKind, template);
            case TRACK -> installTrack(id, subKind, template);
            case PORTAL_ROOM -> installPortalRoom(id, template);
            case BUILDING -> installBuilding(id, template);
            case CHUNK_FRAME, LOST_CITY -> Outcome.UNSUPPORTED;
        };
    }

    /**
     * Write {@code template} into the store {@code kind} names, under {@code id}, and register it.
     *
     * @param subKind the id-space {@code id} lives in — a {@link CarriagePartKind} or a
     *                {@link TrackKind} id — and ignored by the kinds with one flat namespace. A part
     *                or track with no sub kind names nothing openable ({@code standard} is both a
     *                floor and a door), so those arms refuse rather than guess.
     * @param stageId the stage the build was authored in, linked for a whole carriage exactly as a
     *                save links it; ignored when empty or unknown to this install
     */
    public static Outcome install(BuilderPhotoPaths.Kind kind, String id, String subKind,
                                  String stageId, StructureTemplate template, boolean mine) {
        return install(kind, id, subKind, stageId, template, Resolution.AS_IS, "", "", mine);
    }

    /**
     * As {@link #install(BuilderPhotoPaths.Kind, String, String, String, StructureTemplate, boolean)},
     * with the player's answer to a name collision.
     *
     * @param resolution what to do about a name already in use here
     * @param newName    the name the player chose — the local template's new name for
     *                   {@link Resolution#RENAME_EXISTING}, the downloaded build's for
     *                   {@link Resolution#LOAD_AS_NEW}, and ignored otherwise
     * @param mine       whether the build being installed is the downloading player's own — see
     *                   {@link #taken}, the one thing it decides
     */
    public static Outcome install(BuilderPhotoPaths.Kind kind, String id, String subKind,
                                  String stageId, StructureTemplate template,
                                  Resolution resolution, String newName, boolean mine) {
        return install(kind, id, subKind, stageId, template, resolution, newName, "", mine);
    }

    /**
     * As above, with the build's sidecar document — see {@link TemplateSidecars}.
     *
     * @param sidecars the document the relay handed back; blank leaves this install's own sidecars
     *                 for that template untouched
     */
    /**
     * The refusal {@link #install} would answer with before writing anything, or null when it would
     * go ahead. The same checks in the same order, with no side effects — so a question that has to
     * come after the name is settled (the loot-prefab one) can be held back until this says yes,
     * rather than being asked, answered, and then asked again on the collision replay.
     */
    public static Outcome refusal(BuilderPhotoPaths.Kind kind, String id, String subKind,
                                  Resolution resolution, String newName, boolean mine) {
        if (kind == null || id == null || id.isEmpty() || resolution == Resolution.RELOAD) return Outcome.UNSUPPORTED;
        Resolution how = resolution == null ? Resolution.AS_IS : resolution;
        String chosen = newName == null ? "" : newName.trim();
        if (how == Resolution.LOAD_AS_NEW || how == Resolution.RENAME_EXISTING) {
            if (chosen.isEmpty()) return Outcome.UNSUPPORTED;
            return taken(kind, chosen, subKind, mine) ? Outcome.NAME_TAKEN : null;
        }
        if (how == Resolution.AS_IS && taken(kind, id, subKind, mine)) return Outcome.ALREADY_HERE;
        return null;
    }

    public static Outcome install(BuilderPhotoPaths.Kind kind, String id, String subKind,
                                  String stageId, StructureTemplate template,
                                  Resolution resolution, String newName, String sidecars,
                                  boolean mine) {
        if (kind == null || id == null || id.isEmpty() || template == null) return Outcome.UNSUPPORTED;
        Resolution how = resolution == null ? Resolution.AS_IS : resolution;
        if (how == Resolution.RELOAD) return Outcome.UNSUPPORTED;
        String chosen = newName == null ? "" : newName.trim();
        try {
            if (how == Resolution.LOAD_AS_NEW) {
                // The downloaded build takes the new name outright. Nothing local moves, so the only
                // question is whether the name the player picked is free.
                if (chosen.isEmpty()) return Outcome.UNSUPPORTED;
                if (taken(kind, chosen, subKind, mine)) return Outcome.NAME_TAKEN;
                return write(kind, chosen, subKind, stageId, template, sidecars);
            }
            if (how == Resolution.RENAME_EXISTING) {
                if (chosen.isEmpty()) return Outcome.UNSUPPORTED;
                if (taken(kind, chosen, subKind, mine)) return Outcome.NAME_TAKEN;
                // Move the local one aside FIRST. If that fails the download is abandoned, which is
                // the safe direction: the player still has exactly what they had.
                if (!renameLocal(kind, id, subKind, chosen)) return Outcome.FAILED;
                return write(kind, id, subKind, stageId, template, sidecars);
            }
            if (how == Resolution.AS_IS && taken(kind, id, subKind, mine)) return Outcome.ALREADY_HERE;
            // REPLACE falls through with no check at all — overwriting is what was asked for.
            return write(kind, id, subKind, stageId, template, sidecars);
        } catch (Throwable t) {
            LOGGER.error("[DungeonTrain] Builder relay download: could not install {} '{}'", kind.id(), id, t);
            return Outcome.FAILED;
        }
    }

    /**
     * Write the template into its store, register the id, then lay its sidecars down beside it — the
     * collision question already settled.
     *
     * <p>Sidecars last, and only once the template landed: a {@code .variants.json} next to no
     * {@code .nbt} is a file nothing reads and nothing cleans up, whereas a template that briefly has
     * no sidecars is just a template at its defaults. Written under {@code id} — the name the build
     * actually landed under, which for {@code LOAD_AS_NEW} is not the name it was uploaded as.</p>
     */
    private static Outcome write(BuilderPhotoPaths.Kind kind, String id, String subKind,
                                 String stageId, StructureTemplate template,
                                 String sidecars) throws IOException {
        if (bundled(kind, id, subKind)) {
            LOGGER.info("[DungeonTrain] Builder relay download: '{}' {} '{}' shadows the copy the mod ships — "
                    + "the bundled one is untouched, /dt reset default brings it back",
                    kind.id(), subKind == null || subKind.isEmpty() ? "template" : subKind, id);
        }
        Outcome outcome = switch (kind) {
            case CARRIAGE -> installCarriage(id, stageId, template);
            case CARRIAGE_GROUP -> installGroup(id, template);
            case CONTENTS -> installContents(id, template);
            case PART -> installPart(id, subKind, template);
            case TRACK -> installTrack(id, subKind, template);
            case PORTAL_ROOM -> installPortalRoom(id, template);
            // Frames have no relay kind yet: nothing is ever offered for one.
            case CHUNK_FRAME -> Outcome.UNSUPPORTED;
            case BUILDING -> installBuilding(id, template);
            // Official Lost City buildings are never installed — Big Lost City is All Rights Reserved.
            case LOST_CITY -> Outcome.UNSUPPORTED;
        };
        if (outcome == Outcome.INSTALLED) TemplateSidecars.apply(kind, subKind, id, sidecars);
        return outcome;
    }

    /**
     * Whether {@code id} is a name this install will not write over — the collision question, whole.
     *
     * <p>Two tiers and one distinction. {@link #occupied} — saved work — always counts: overwriting
     * it is the one outcome here that can destroy something. The <b>bundled</b> tier counts only for
     * somebody else's build, and that asymmetry is the point. Shadowing a built-in by pressing a
     * button on a build you found through a creator search is the surprise the check was written to
     * prevent; doing it to fetch <em>your own</em> build back is the request itself, and refusing it
     * made every one of the 161 shipped contents sub-variants — and any build sharing a shipped
     * part, rail or room name — permanently un-loadable by its own author.</p>
     */
    private static boolean taken(BuilderPhotoPaths.Kind kind, String id, String subKind, boolean mine) {
        return occupied(kind, id, subKind) || (!mine && bundled(kind, id, subKind));
    }

    /**
     * Whether this install has <b>saved work</b> of {@code kind} under {@code id} — a file in its own
     * library, and nothing else.
     *
     * <p>The bundled tier is deliberately not counted, and that is the whole rule: a name only the
     * jar holds is not the player's work, so a download landing on it destroys nothing. It writes
     * into the config dir and shadows the jar's copy for this install, which {@code /dt reset
     * default} undoes and which is what a player asking for their own build back is asking for.
     * Counting it instead made every one of the 161 shipped contents sub-variants — and any build
     * sharing a shipped part, rail or room name — permanently un-loadable, because a name the mod
     * ships is occupied on every install of the mod.</p>
     *
     * <p>Refusing over a saved copy stays: that one may be newer than the relay's, or a different
     * build that merely shares a name, and overwriting it is the one outcome here that can lose
     * something. Whether the bundled tier joins it depends on whose build is landing — see
     * {@link #taken}, which is what callers ask.</p>
     */
    public static boolean occupied(BuilderPhotoPaths.Kind kind, String id, String subKind) {
        if (kind == null || id == null || id.isEmpty()) return false;
        return switch (kind) {
            case CARRIAGE -> {
                CarriageVariant variant = CarriageVariantRegistry.find(id).orElse(null);
                yield WholeCarriageTemplateStore.exists(WholeCarriage.of(id))
                        || (variant != null && CarriageTemplateStore.exists(variant));
            }
            case CARRIAGE_GROUP -> CarriageGroupTemplateStore.exists(CarriageGroup.of(id));
            case CONTENTS -> {
                CarriageContents existing = CarriageContentsRegistry.find(id).orElse(null);
                yield existing != null && CarriageContentsStore.exists(existing);
            }
            case PART -> {
                CarriagePartKind partKind = CarriagePartKind.fromId(subKind);
                yield partKind != null && CarriagePartTemplateStore.exists(partKind, id);
            }
            case TRACK -> {
                TrackKind trackKind = TrackKind.fromId(subKind);
                yield trackKind != null && TrackVariantStore.exists(trackKind, id);
            }
            case PORTAL_ROOM -> PortalRoomTemplateStore.exists(id);
            case CHUNK_FRAME -> games.brennan.dungeontrain.portal.chunkframe.ChunkFrameRegistry.names().contains(id);
            case BUILDING -> games.brennan.dungeontrain.building.BuildingRegistry.contains(id);
            case LOST_CITY -> games.brennan.dungeontrain.building.LostCityReferences.find(id).isPresent();
        };
    }

    /**
     * Every name of {@code kind} this install will not write over — {@link #taken}, asked of a whole
     * id space instead of one name.
     *
     * <p>Sent to the screen that asks a player to name a copy, so it can offer a name that is free
     * and say so when the one they typed is not. It walks the kind's own registry and keeps what
     * {@link #taken} refuses, rather than restating the rule: a list built from a second opinion
     * would put the screen and the refusal out of step, which is the one way a naming prompt can
     * waste an answer the player already gave.</p>
     *
     * <p>A snapshot, and only ever a convenience. The server asks {@link #taken} again on the press
     * that follows, and that answer is the authority.</p>
     */
    public static List<String> takenNames(BuilderPhotoPaths.Kind kind, String subKind, boolean mine) {
        if (kind == null) return List.of();
        List<String> candidates = switch (kind) {
            case CARRIAGE -> {
                List<String> ids = new ArrayList<>(WholeCarriageRegistry.ids());
                for (CarriageVariant v : CarriageVariantRegistry.allVariants()) ids.add(v.id());
                yield ids;
            }
            case CARRIAGE_GROUP -> CarriageGroupRegistry.ids();
            case CONTENTS -> CarriageContentsRegistry.allContents().stream().map(CarriageContents::id).toList();
            case PART -> {
                CarriagePartKind partKind = CarriagePartKind.fromId(subKind);
                yield partKind == null ? List.<String>of() : CarriagePartRegistry.registeredNames(partKind);
            }
            case TRACK -> {
                TrackKind trackKind = TrackKind.fromId(subKind);
                yield trackKind == null ? List.<String>of() : TrackVariantRegistry.namesFor(trackKind);
            }
            case PORTAL_ROOM -> TrackVariantRegistry.namesFor(TrackKind.PORTAL_ROOM);
            case CHUNK_FRAME -> games.brennan.dungeontrain.portal.chunkframe.ChunkFrameRegistry.names();
            case BUILDING -> games.brennan.dungeontrain.building.BuildingRegistry.names();
            case LOST_CITY -> games.brennan.dungeontrain.building.LostCityReferences.all().stream().map(games.brennan.dungeontrain.building.LostCityReferences.Reference::name).toList();
        };

        List<String> out = new ArrayList<>();
        for (String name : candidates) {
            if (name == null || name.isEmpty() || out.contains(name)) continue;
            if (taken(kind, name, subKind, mine)) out.add(name);
        }
        return out;
    }

    /**
     * Whether the mod jar ships a template of {@code kind} under {@code id}.
     *
     * <p>Not a collision — see {@link #occupied}. Read for one thing only: to say in the log that an
     * install has just shadowed a built-in, which is invisible from the game and worth being able to
     * find afterwards.</p>
     */
    private static boolean bundled(BuilderPhotoPaths.Kind kind, String id, String subKind) {
        if (kind == null || id == null || id.isEmpty()) return false;
        return switch (kind) {
            case CARRIAGE -> {
                CarriageVariant variant = CarriageVariantRegistry.find(id).orElse(null);
                yield variant != null && CarriageTemplateStore.bundled(variant);
            }
            case CARRIAGE_GROUP -> false;   // groups have no bundled tier
            case CONTENTS -> {
                CarriageContents existing = CarriageContentsRegistry.find(id).orElse(null);
                yield existing != null && CarriageContentsStore.bundled(existing);
            }
            case PART -> {
                CarriagePartKind partKind = CarriagePartKind.fromId(subKind);
                yield partKind != null && CarriagePartTemplateStore.bundled(partKind, id);
            }
            case TRACK -> {
                TrackKind trackKind = TrackKind.fromId(subKind);
                yield trackKind != null && TrackVariantStore.bundled(trackKind, id);
            }
            case PORTAL_ROOM -> TrackVariantStore.bundled(TrackKind.PORTAL_ROOM, id);
            case CHUNK_FRAME -> games.brennan.dungeontrain.portal.chunkframe.ChunkFrameStore.isBundled(id);
            case BUILDING -> games.brennan.dungeontrain.building.BuildingStore.isBundled(id);
            case LOST_CITY -> true;
        };
    }

    /**
     * Move the local template of {@code kind} from {@code id} to {@code newId}, registry and all.
     *
     * <p>File first, then the registry, then unregister the old name — the same ordering the writes
     * use and for the same reason: an interruption must never leave a registered name with no file
     * behind it. Only a saved copy can move; a bundled built-in has nothing in the config dir to
     * rename, and this answers false rather than pretending otherwise.</p>
     *
     * <p>A build's byline travels with it ({@link BuildCredits#move}). The template being moved
     * aside is usually one the player made, which has no byline and so moves nothing — but it can
     * itself be a download, and a credit left behind on the old name would end up captioning the
     * build that lands there next.</p>
     */
    private static boolean renameLocal(BuilderPhotoPaths.Kind kind, String id, String subKind,
                                       String newId) throws IOException {
        boolean moved = renameTemplate(kind, id, subKind, newId);
        if (moved) BuildCredits.move(kind, subKind, id, newId);
        return moved;
    }

    /** The move itself, per store — see {@link #renameLocal}, which is what callers ask. */
    private static boolean renameTemplate(BuilderPhotoPaths.Kind kind, String id, String subKind,
                                          String newId) throws IOException {
        switch (kind) {
            case CARRIAGE -> {
                boolean whole = WholeCarriageTemplateStore.rename(id, newId);
                boolean shell = CarriageTemplateStore.rename(id, newId);
                if (!whole && !shell) return false;
                if (whole) WholeCarriageRegistry.register(WholeCarriage.of(newId));
                if (shell) {
                    CarriageVariantRegistry.register(new CarriageVariant.Custom(newId));
                    CarriageVariantBlocks.rename(id, newId);
                    CarriageVariantRegistry.unregister(id);
                }
                return true;
            }
            case CARRIAGE_GROUP -> {
                if (!CarriageGroupTemplateStore.rename(id, newId)) return false;
                CarriageGroupRegistry.register(CarriageGroup.of(newId));
                // Its documents go with it: left behind, they would be inherited by whatever build
                // lands on the old name next.
                WholeVariantBlocks.rename(WholeKind.GROUP, id, newId);
                ContainerContentsStore.rename(BlockVariantPlot.wholeKey(WholeKind.GROUP, id),
                        BlockVariantPlot.wholeKey(WholeKind.GROUP, newId));
                return true;
            }
            case CONTENTS -> {
                if (!CarriageContentsStore.rename(id, newId)) return false;
                CarriageContentsVariantBlocks.rename(id, newId);
                CarriageContentsRegistry.register(new CarriageContents.Custom(newId));
                return true;
            }
            case PART -> {
                CarriagePartKind partKind = CarriagePartKind.fromId(subKind);
                if (partKind == null || !CarriagePartTemplateStore.rename(partKind, id, newId)) return false;
                CarriagePartRegistry.register(partKind, newId);
                CarriagePartRegistry.unregister(partKind, id);
                return true;
            }
            case TRACK -> {
                TrackKind trackKind = TrackKind.fromId(subKind);
                if (trackKind == null || !TrackVariantStore.rename(trackKind, id, newId)) return false;
                TrackVariantRegistry.register(trackKind, newId);
                TrackVariantRegistry.unregister(trackKind, id);
                return true;
            }
            case PORTAL_ROOM -> {
                if (!TrackVariantStore.rename(TrackKind.PORTAL_ROOM, id, newId)) return false;
                // Rooms are discovered by a directory scan that runs at server start, so without
                // this pair the name the file just moved TO is unknown for the rest of the session:
                // missing from the editor's Portals list, and "Unknown dimensional carriage" from
                // the enter command. Unregistering the old name is right even though the caller
                // writes the download under it next — the file really has moved away, and the write
                // registers it again.
                TrackVariantRegistry.register(TrackKind.PORTAL_ROOM, newId);
                TrackVariantRegistry.unregister(TrackKind.PORTAL_ROOM, id);
                // The room's remembered size is filed under its name; drop the stale entry so the
                // next read measures the template rather than trusting the old name's number.
                PortalRoomSizes.forget(id);
                return true;
            }
            case BUILDING -> {
                // Only the player's own copy can move; a shipped building has no file of theirs.
                CompoundTag tag = BuildingStore.readPlayerTag(id).orElse(null);
                if (tag == null || !Buildings.NAME.matcher(newId).matches()) return false;
                BuildingMeta meta = BuildingMeta.load(id);
                BuildingStore.save(newId, tag, false);
                if (!BuildingStore.isShipped(newId)) BuildingMeta.save(newId, meta, false);
                BuildingStore.deleteFiles(id, false);
                BuildingMeta.delete(id);
                // Appended, and the old name left registered: the caller writes the download under
                // it next, and re-sorting the roster here would move every plot after it in a
                // Buildings tab that is already stamped.
                BuildingRegistry.register(newId);
                BuildingSizes.settle(newId, BuildingSizes.sizeIn(tag));
                BuildingSizes.forget(id);
                MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
                BuildingWorldgen.evict(server, id);
                BuildingWorldgen.evict(server, newId);
                restampIfShowing(server, newId);
                return true;
            }
            // No store of the player's to move: frames are never offered, groups handled above,
            // and an official Lost City building is not a file.
            case CHUNK_FRAME, LOST_CITY -> { }
        }
        return false;
    }

    /**
     * A whole carriage, written twice — once as the whole carriage the builder made, once as the
     * carriage shell the spawn pool picks from. Both, for the same reason {@code BuilderSave} writes
     * both: the train generator has no idea whole carriages exist, so a build that existed only in
     * the first store would never appear in a train.
     */
    private static Outcome installCarriage(String id, String stageId, StructureTemplate template)
            throws IOException {
        WholeCarriage wholeCarriage = WholeCarriage.of(id);
        CarriageVariant variant = variantFor(id).orElse(null);
        if (variant == null) return Outcome.FAILED;
        WholeCarriageTemplateStore.save(wholeCarriage, template);
        WholeCarriageRegistry.register(wholeCarriage);
        CarriageTemplateStore.save(variant, template);
        linkStage(variant.id(), stageId);
        LOGGER.info("[DungeonTrain] Builder relay download: installed carriage '{}'", id);
        return Outcome.INSTALLED;
    }

    private static Outcome installGroup(String id, StructureTemplate template) throws IOException {
        CarriageGroup group = CarriageGroup.of(id);
        CarriageGroupTemplateStore.save(group, template);
        CarriageGroupRegistry.register(group);
        LOGGER.info("[DungeonTrain] Builder relay download: installed carriage group '{}'", id);
        return Outcome.INSTALLED;
    }

    private static Outcome installContents(String id, StructureTemplate template) throws IOException {
        CarriageContents existing = CarriageContentsRegistry.find(id).orElse(null);
        if (existing != null) {
            CarriageContentsStore.save(existing, template);
        } else {
            CarriageContents.Custom created = new CarriageContents.Custom(id);
            CarriageContentsStore.save(created, template);
            if (!CarriageContentsRegistry.register(created)) {
                // A reserved name — the same refusal BuilderSave raises rather than shadowing a
                // built-in room with a downloaded one.
                LOGGER.warn("[DungeonTrain] Builder relay download: '{}' is a reserved contents name", id);
                return Outcome.FAILED;
            }
            // Opt-in: a downloaded room starts off in every carriage until an editor switches it on.
            // The weights sidecar applied after this merges weight + gate only, so the mark survives.
            CarriageContentsWeights.markNewOptIn(id);
        }
        LOGGER.info("[DungeonTrain] Builder relay download: installed contents '{}'", id);
        return Outcome.INSTALLED;
    }

    private static Outcome installPart(String id, String subKind, StructureTemplate template) throws IOException {
        CarriagePartKind partKind = CarriagePartKind.fromId(subKind);
        if (partKind == null) return Outcome.UNSUPPORTED;
        CarriagePartTemplateStore.save(partKind, id, template);
        CarriagePartRegistry.register(partKind, id);
        LOGGER.info("[DungeonTrain] Builder relay download: installed {} part '{}'", partKind.id(), id);
        return Outcome.INSTALLED;
    }

    private static Outcome installTrack(String id, String subKind, StructureTemplate template) throws IOException {
        TrackKind trackKind = TrackKind.fromId(subKind);
        if (trackKind == null) return Outcome.UNSUPPORTED;
        TrackVariantStore.save(trackKind, id, template);
        TrackVariantRegistry.register(trackKind, id);
        LOGGER.info("[DungeonTrain] Builder relay download: installed track {} '{}'", trackKind.id(), id);
        return Outcome.INSTALLED;
    }

    /**
     * A portal room: write the file, then register the name — the ordering every arm here uses.
     *
     * <p>The write covers half of a room's discovery on its own ({@code PortalRoomTemplateStore.save}
     * settles the size into {@link PortalRoomSizes}), and rooms are otherwise found by scanning their
     * directory — but that scan runs at startup. Without the register the name is unknown for the
     * rest of the session, and everything that addresses a room by name goes through
     * {@link TrackVariantRegistry}: the room is missing from the editor's list, and the Open this
     * screen fires straight after the download ({@code dungeontrain editor portals enter <name>})
     * fails with "Unknown dimensional carriage" on a build that had just installed cleanly.</p>
     *
     * <p>No {@code PortalRoomEditor.relayout} around the register, unlike
     * {@code PortalRoomEditor.createFromBuiltIn}: {@code enter} primes the sizes and stamps every
     * plot on the way in, so the row rebuilds itself — and relayout writes blocks into the world,
     * which in a builder world or an ordinary one (where this button also lives, and where no editor
     * row was ever stamped) would put plots into terrain nothing asked for.</p>
     */
    private static Outcome installPortalRoom(String id, StructureTemplate template) throws IOException {
        PortalRoomTemplateStore.save(id, template);
        TrackVariantRegistry.register(TrackKind.PORTAL_ROOM, id);
        LOGGER.info("[DungeonTrain] Builder relay download: installed portal room '{}'", id);
        return Outcome.INSTALLED;
    }

    /**
     * A building: write the file, register the name, and drop worldgen's cached copy so the next
     * chunk places the downloaded one.
     *
     * <p>Refused, rather than clamped, when the name or the size is not one a building may have —
     * the relay holds what an author uploaded, and a download that silently lost its top floors
     * would be a different building under the same name. A new building takes the default roster
     * weight unless its sidecar says otherwise ({@code TemplateSidecars.apply} runs after this).</p>
     */
    private static Outcome installBuilding(String id, StructureTemplate template) throws IOException {
        Vec3i size = template.getSize();
        if (!Buildings.NAME.matcher(id).matches() || !Buildings.clamp(size).equals(size)) {
            LOGGER.warn("[DungeonTrain] Builder relay download: '{}' ({}) is not a building this install can hold",
                    id, size);
            return Outcome.UNSUPPORTED;
        }
        BuildingStore.save(id, template.save(new CompoundTag()), false);
        if (!BuildingStore.isShipped(id)) BuildingMeta.save(id, BuildingMeta.load(id), false);
        BuildingRegistry.register(id);
        BuildingSizes.settle(id, size);
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        BuildingWorldgen.evict(server, id);
        restampIfShowing(server, id);
        LOGGER.info("[DungeonTrain] Builder relay download: installed building '{}'", id);
        return Outcome.INSTALLED;
    }

    /**
     * Put a building's plot back in step with its file, when the Buildings tab is the one standing.
     *
     * <p>The other kinds leave this to the editor's enter command, which stamps on the way in. A
     * building is opened by walking to its plot instead — entering would restamp over unsaved work —
     * so a plot nobody stamps here stays as it was: empty for a build that just arrived, and the old
     * blocks for one that was replaced. With another tab standing there is no plot to touch, and
     * entering Buildings stamps every one from disk.</p>
     */
    private static void restampIfShowing(MinecraftServer server, String id) {
        if (server == null || !EditorStampedCategoryState.isActive(EditorCategory.BUILDINGS)) return;
        BuildingEditor.restamp(server.overworld(), id);
    }

    /** The variant to write a carriage under — the registered one, or a new custom. See {@code BuilderSave.variantFor}. */
    private static Optional<CarriageVariant> variantFor(String id) {
        Optional<CarriageVariant> existing = CarriageVariantRegistry.find(id);
        if (existing.isPresent()) return existing;
        CarriageVariant.Custom created = new CarriageVariant.Custom(id);
        if (!CarriageVariantRegistry.register(created)) {
            LOGGER.warn("[DungeonTrain] Builder relay download: could not register '{}'", id);
            return CarriageVariantRegistry.find(id);
        }
        return Optional.of(created);
    }

    /**
     * Link the downloaded carriage to the stage it was authored in, when this install has that stage.
     * Silently skipped otherwise — a stage the relay names and this world has never heard of is not
     * an error, it is a build made against content this install does not have.
     */
    private static void linkStage(String variantId, String stageId) throws IOException {
        if (stageId == null || stageId.isEmpty() || !StageStore.exists(stageId)) return;
        CarriageWeights.setStage(variantId, stageId);
        LOGGER.info("[DungeonTrain] Builder relay download: linked carriage {} to stage {}", variantId, stageId);
    }
}
