package games.brennan.dungeontrain.template;

import games.brennan.dungeontrain.editor.CarriageContentsEditor;
import games.brennan.dungeontrain.editor.CarriageContentsStore;
import games.brennan.dungeontrain.editor.CarriageEditor;
import games.brennan.dungeontrain.editor.CarriagePlotEditor;
import games.brennan.dungeontrain.editor.CarriagePartEditor;
import games.brennan.dungeontrain.editor.CarriagePartRegistry;
import games.brennan.dungeontrain.editor.CarriagePartTemplateStore;
import games.brennan.dungeontrain.editor.CarriageTemplateStore;
import games.brennan.dungeontrain.editor.EditorPlotArrival;
import games.brennan.dungeontrain.editor.EditorPlotScope;
import games.brennan.dungeontrain.editor.EditorPlotSnapshots;
import games.brennan.dungeontrain.editor.EditorSaveAsKinds;
import games.brennan.dungeontrain.editor.EditorTemplateAddress;
import games.brennan.dungeontrain.editor.TemplateSidecars;
import games.brennan.dungeontrain.editor.BlockVariantPlot;
import games.brennan.dungeontrain.editor.ContainerContentsStore;
import games.brennan.dungeontrain.editor.PlotCategory;
import games.brennan.dungeontrain.editor.PillarTemplateStore;
import games.brennan.dungeontrain.editor.PortalRoomEditor;
import games.brennan.dungeontrain.editor.PortalRoomTemplateStore;
import games.brennan.dungeontrain.portal.PortalCarriageBuilder;
import games.brennan.dungeontrain.portal.PortalRoomLayout;
import games.brennan.dungeontrain.portal.PortalRoomSizes;
import games.brennan.dungeontrain.editor.TrackSideEditors;
import games.brennan.dungeontrain.editor.TrackPlotLocator;
import games.brennan.dungeontrain.editor.TrackTemplateStore;
import games.brennan.dungeontrain.editor.TunnelTemplateStore;
import games.brennan.dungeontrain.editor.WholeCarriageTemplateStore;
import games.brennan.dungeontrain.editor.CarriageGroupTemplateStore;
import games.brennan.dungeontrain.editor.WholeCarriageEditor;
import games.brennan.dungeontrain.editor.WholePlotEditor;
import games.brennan.dungeontrain.net.EditorStatusPacket;
import games.brennan.dungeontrain.track.PillarAdjunct;
import games.brennan.dungeontrain.track.PillarSection;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantRegistry;
import games.brennan.dungeontrain.track.variant.TrackVariantWeights;
import games.brennan.dungeontrain.train.CarriageContents;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import games.brennan.dungeontrain.train.CarriageContentsRegistry;
import games.brennan.dungeontrain.train.CarriageContentsWeights;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriagePartKind;
import games.brennan.dungeontrain.train.CarriagePartPlacer;
import games.brennan.dungeontrain.train.CarriagePlacer;
import games.brennan.dungeontrain.train.CarriageVariant;
import games.brennan.dungeontrain.train.CarriageVariantRegistry;
import games.brennan.dungeontrain.train.CarriageWeights;
// Not importing train.WholeCarriage: the nested record below owns that simple name inside this
// file, so the identity type is spelled out in full where it appears.
import games.brennan.dungeontrain.train.WholeCarriagePlacer;
import games.brennan.dungeontrain.train.WholeCarriageRegistry;
import games.brennan.dungeontrain.train.CarriageGroupPlacer;
import games.brennan.dungeontrain.train.CarriageGroupRegistry;
import games.brennan.dungeontrain.train.WholeKind;
import games.brennan.dungeontrain.train.WholeWeights;
import games.brennan.dungeontrain.tunnel.TunnelPlacer.TunnelVariant;
import games.brennan.dungeontrain.tunnel.TunnelPlacer;
import games.brennan.dungeontrain.track.TrackPlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * One editable, saveable, in-game-placeable model — the unified identity
 * type for every dungeon-train subsystem that authors and registers
 * structure templates. Each permittee corresponds to one
 * {@link TemplateKind}.
 *
 * <p>Sealed so dispatch in {@code SaveCommand}, {@code ResetCommand}, and
 * editor flows can treat all kinds exhaustively without caring about the
 * underlying storage split. Records are immutable identifiers — placement
 * code lives in the per-subsystem static helpers
 * ({@code train.CarriagePlacer}, {@code tunnel.TunnelPlacer}, etc.) and
 * persistence lives in the corresponding {@code *TemplateStore} /
 * {@code *VariantStore} classes.
 *
 * <p>{@link #id()} is the stable command-token identifier
 * ({@code standard}, {@code pillar_top}, {@code tunnel_section},
 * {@code track}). {@link #displayName()} is the richer HUD string that
 * also includes the variant name where relevant
 * ({@code track / default}, {@code pillar / bottom / default},
 * {@code tunnel / section / default}).
 *
 * <p>Capability metadata ({@link #kind()}, {@link #type()},
 * {@link #isBuiltin()}, {@link #canPromote()}) is informational in this
 * revision — Phase 2 of the unification plan will collapse the per-kind
 * dispatch in {@code SaveCommand.promoteOne} onto these accessors. Phase 1
 * is purely additive.
 */
public sealed interface Template
    permits Template.Carriage,
            Template.Contents,
            Template.WholeCarriage,
            Template.WholeHalf,
            Template.CarriageGroup,
            Template.Part,
            Template.TrackSide,
            Template.ChunkFrame,
            Template.Building,
            Template.LostCity,
            Template.Staged {

    /** Stable command-token identifier — used by EditorMenuScreen + commands. */
    String id();

    /** Human-readable display string for the HUD. Defaults to {@link #id()}. */
    default String displayName() { return id(); }

    /** Top-level subsystem this template belongs to. */
    TemplateKind kind();

    /**
     * Sub-type within {@link #kind()}, if applicable —
     * {@code CarriageType.STANDARD} for built-in carriages,
     * {@code CarriagePartKind.FLOOR} for the floor part, etc.
     * Returns {@code Optional.empty()} for kinds without sub-types
     * (today: track) and for {@code Custom} variants whose type is implicit.
     */
    default Optional<TemplateType> type() { return Optional.empty(); }

    /**
     * True for templates that ship inside the mod jar. Custom user-authored
     * variants under {@code config/dungeontrain/...} are not built-in. The
     * synthetic "default" name common to track / pillar / adjunct / tunnel
     * is also considered built-in (it always exists; the bundled tier
     * controls whether it has shipped geometry).
     */
    boolean isBuiltin();

    /**
     * True if this template has a bundled-resource tier that
     * {@code /dt save default} can write through to. Mirrors the per-kind
     * arms in {@code SaveCommand.promoteOne} and
     * {@code SaveCommand.promoteOneSilent}: contents and tunnel templates
     * have no bundled tier; custom carriages cannot promote (only their
     * built-ins can).
     */
    boolean canPromote();

    /**
     * Persistence handle for save/promote operations. Phase-2 dispatch
     * sites ({@code SaveCommand}) call {@link Stores#save} /
     * {@link Stores#promote} which forward to this store with the right
     * type. Each record returns a per-discriminator singleton from the
     * corresponding {@code *TemplateStore.adapter(...)} factory; the
     * underlying static methods stay the source of truth for actual
     * I/O — the adapter is a thin wrapper that reports a uniform
     * {@link SaveResult}.
     */
    TemplateStore<? extends Template> store();

    /**
     * Discovery handle for built-ins / customs / lookup. Symmetric to
     * {@link #store()}: each record returns a per-discriminator singleton
     * from the corresponding {@code *Registry.adapter(...)} factory.
     */
    TemplateRegistry<? extends Template> registry();

    /**
     * Pick weight for the editor HUD overlay. Returns
     * {@link EditorStatusPacket#NO_WEIGHT} for kinds without a weight pool
     * (today: parts). Phase-3 collapse target — replaces the per-kind
     * {@code instanceof} chain in {@code VariantOverlayRenderer.weightFor}.
     */
    int weight();

    /**
     * Spawn gate for this template — the min/max Diff-Level band + worldgen phase set in which it is
     * eligible. {@link TemplateGate#DEFAULT} (eligible at every level and phase) for kinds without a
     * gate pool (today: parts). Sourced from the same per-id weight store as {@link #weight()}, so
     * the train generator can drop out-of-band / out-of-phase templates from the candidate pool
     * before the weighted pick. Default is {@link TemplateGate#DEFAULT} so kinds added in future stay
     * NPE-safe.
     */
    default TemplateGate gate() { return TemplateGate.DEFAULT; }

    /**
     * The Stage this template is linked to, or {@code ""} (Custom) when it has an inline gate. When
     * non-empty, {@link #gate()} returns that Stage's gate live, and the editor renders a Stage chip
     * instead of the editable cells. {@code ""} for kinds without a per-template stage link (parts).
     */
    default String stageId() { return ""; }

    /**
     * Bare variant-name segment for the editor HUD and command splicing —
     * what {@code /dt editor weight <kind> <name> ...} expects. Defaults
     * to {@link #id()} so future kinds without a separate name field stay
     * NPE-safe; overridden on records that carry an explicit name.
     */
    default String variantName() { return id(); }

    /**
     * Re-stamp this template's editor plot from the normal tier resolution
     * (config → bundled → fallback). Default no-op for kinds without a
     * dedicated editor (parts use a dedicated entry path). Phase-3
     * collapse target — replaces the per-kind chain in
     * {@code ResetCommand.resetToSaved}.
     */
    default void restampPlot(ServerLevel level, CarriageDims dims) {}

    /**
     * {@code /dt reset}: put this template's editor plot back to what is saved. Defaults to
     * {@link #restampPlot}; kinds whose reset means more than a stamp from disk (a dimensional
     * carriage also reverts its size and forgets its resize memory) override it, so that a plain
     * category fill — which also goes through {@link #restampPlot} — never does the extra work.
     */
    default void resetEditorPlot(ServerLevel level, CarriageDims dims) { restampPlot(level, dims); }

    /**
     * Put {@code player} on (or in) this template's editor plot — the one dispatch for "enter this
     * model's editor". Every record answers: {@code /dt editor <category>} lands on the first model
     * through it, and the plot panel's Enter / Go here go through {@link #enterInside} /
     * {@link #walkTo} below.
     *
     * @param onTop  roof landing in front of the plot's menu; else {@code inside} says where
     * @param stamp  erase + restamp the plot first. The category entry passes {@code false}: it has
     *               just stamped (or queued) the plot itself
     * @param inside where an {@code onTop == false} landing aims. Kinds whose plot has no doorway
     *               (track-side, parts, buildings, frames) land at the centre regardless
     */
    void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside);

    /**
     * The X menu's Go here: a walk to the plot, not a reload — restamps only when the player is not
     * already standing in it. Restamping a plot you are standing in would throw away every unsaved
     * edit for the sake of a few blocks' teleport. Kinds whose walk never restamps override.
     */
    default void walkTo(ServerPlayer player, boolean onTop) {
        // A category fill still going has this plot queued: stamp it now, alone, and leave the
        // rest to fill behind the player. That stamp is the reload, so there is no second one.
        boolean fresh = games.brennan.dungeontrain.editor.EditorCategory.bringPlotForward(player, this);
        enter(player, onTop, !fresh && !EditorPlotScope.standingIn(player, this), EditorPlotArrival.Inside.FRONT_DOOR);
    }

    /** The plot panel's Enter button: land inside at {@code inside}, restamping unless already standing in the plot. */
    default void enterInside(ServerPlayer player, EditorPlotArrival.Inside inside) {
        boolean fresh = games.brennan.dungeontrain.editor.EditorCategory.bringPlotForward(player, this);
        enter(player, false, !fresh && !EditorPlotScope.standingIn(player, this), inside);
    }

    /**
     * True iff this template has a bundled-tier copy that
     * {@code /dt reset default} can re-stamp from. Distinct from
     * {@link #canPromote()} (which gates writes): both happen to be
     * {@code false} for contents and tunnel today, but the read/write
     * distinction is preserved against future divergence. Default delegates
     * to {@link #canPromote()}.
     */
    default boolean hasBundledTier() { return canPromote(); }

    /**
     * Bundled {@link StructureTemplate} for {@code /dt reset default}.
     * Empty when no bundled copy exists for this id (custom carriage
     * with no shipped tier; contents and tunnel always empty).
     */
    Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims);

    /**
     * Editor-plot world origin for this template — the position
     * {@code /dt editor X} teleports to and the corner {@code /dt reset
     * default} stamps the bundled copy at. Returns {@code null} when this
     * template's plot is not registered in the editor world today
     * (e.g. unknown contents, missing carriage variant).
     */
    BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims);

    /**
     * Footprint of this template's editor plot — {@code (length, height,
     * width)} as a {@link Vec3i}. Used by {@code SaveCommand.isPlotEmpty}
     * to scan the plot region for non-air blocks; varies per kind because
     * carriages / contents use full {@link CarriageDims}, pillars are
     * 1-wide columns, tunnels have fixed dims, etc.
     */
    Vec3i plotSize(CarriageDims dims);

    /**
     * Erase the editor plot before re-stamping the bundled default.
     * Default no-op; only carriages override (their hardcoded fallback
     * leaves stale air patches that the bundled stamp won't overwrite).
     */
    default void eraseEditorPlot(ServerLevel level, BlockPos origin, CarriageDims dims) {}

    /**
     * Place this template into the world at {@code origin}. For carriages /
     * contents / parts the origin is the carriage shell anchor; for tunnels
     * it's the tunnel section / portal corner.
     *
     * <p>Each record's override delegates to the existing per-subsystem static
     * placer ({@link CarriagePlacer#placeAt}, etc.) — this method is the
     * dispatch surface only, so callers ({@code TrainAssembler}, future
     * placement consumers) can route through {@code Template} without
     * {@code instanceof}-ing the model first.</p>
     *
     * <p>The runtime context bundle ({@link PlaceContext}) carries optional
     * per-call inputs (seed, carriage index, mirror flag) that vary by kind.
     * Records that don't need a field ignore it; pass
     * {@link PlaceContext#EMPTY} if you have nothing to supply. The default
     * is a no-op so kinds whose placement happens outside editor scope
     * (track / pillar / adjunct via {@code TrackGenerator}) don't need to
     * override.</p>
     */
    default void placeAt(ServerLevel level, BlockPos origin, CarriageDims dims, PlaceContext ctx) {}


    // ---- per-kind facts (OOP review §4) ----
    //
    // Every string or store that used to be re-encoded in a switch somewhere else is answered here,
    // by the record, so a new kind has to answer each one to compile. The spellings themselves stay
    // with the store that reads them (BlockVariantPlot's key helpers, TemplateSidecars' lists); the
    // record is the one place that says which spelling is its own.

    /**
     * The {@link ContainerContentsStore} / {@link BlockVariantPlot} plot key — {@code carriage:<id>},
     * {@code part:<kind>:<name>}, {@code track:<kind>:<name>} … — or empty for a kind whose plot has
     * no containers store (buildings, official Lost City buildings).
     */
    Optional<String> plotKey();

    /**
     * The {@code modelId} the dirty scan ({@code EditorDirtyCheck.findDirty}) files this template
     * under, within {@link #plotCategory()}'s rows — what {@code /dt save model <category> <id>} and
     * the relay download's "has unsaved edits?" question compare against. Empty for a kind the scan
     * does not cover (parts, official Lost City buildings). Inverted by
     * {@code editor.TemplateDirtyKeys}.
     */
    Optional<String> dirtyKey();

    /** The {@link EditorPlotSnapshots} key this plot's saved baseline is remembered under, or empty for kinds without one. */
    Optional<String> snapshotKey();

    /** The addressable category this template's rows file under. */
    PlotCategory plotCategory();

    /**
     * Every sidecar file this template could have beside its {@code .nbt}, whether or not it exists
     * — the containers store last. What the relay document, the New copy and a rename enumerate.
     */
    List<TemplateSidecars.Sidecar> sidecars();

    /**
     * Drop whatever the sidecar stores have cached for this template — a file written underneath a
     * store (a download's Replace, a save-as restore) has to be announced. Explicitly nothing for
     * kinds whose stores read disk each time.
     */
    void invalidateSidecarCaches();

    /** The {@code weights.json} entry this kind keeps per id, or empty for kinds with none of their own. */
    Optional<TemplateWeightStore> weightStore();

    /** The {@link TrackKind} whose row, weights file and variant store hold this template; empty off the track side. */
    default Optional<TrackKind> trackKind() { return Optional.empty(); }

    /** The three-string wire form of this template — the Save-as round trip; see {@link EditorTemplateAddress#resolve}. */
    EditorTemplateAddress address();

    /** The Save-as steps for this kind. */
    EditorSaveAsKinds.Adapter saveAs();

    /**
     * The five kinds whose variants live under a {@link TrackKind}: a name can be swapped for another
     * of the same kind. Sealed so a switch over it is exhaustive without a default.
     */
    sealed interface TrackSide extends Template permits Track, Pillar, Adjunct, Tunnel, PortalRoom {
        /** The same kind of template, called {@code name}. */
        TrackSide withName(String name);
    }

    record Carriage(CarriageVariant variant) implements Template {
        public Carriage {
            Objects.requireNonNull(variant, "variant");
        }

        @Override
        public String id() {
            return variant.id();
        }

        @Override
        public TemplateKind kind() {
            return TemplateKind.CARRIAGE;
        }

        @Override
        public Optional<TemplateType> type() {
            if (variant instanceof CarriageVariant.Builtin builtin) {
                return Optional.of(builtin.type());
            }
            return Optional.empty();
        }

        @Override
        public boolean isBuiltin() {
            return variant.isBuiltin();
        }

        @Override
        public boolean canPromote() {
            // Custom variants have no bundled tier — only built-ins can promote.
            return variant.isBuiltin();
        }

        @Override public TemplateStore<Carriage> store() { return CarriageTemplateStore.adapter(); }
        @Override public TemplateRegistry<Carriage> registry() { return CarriageVariantRegistry.adapter(); }

        @Override public int weight() { return CarriageWeights.current().weightFor(variant.id()); }
        @Override public TemplateGate gate() { return CarriageWeights.current().gateFor(variant.id()); }
        @Override public String stageId() { String s = CarriageWeights.current().stageIdFor(variant.id()); return s == null ? "" : s; }
        @Override public String variantName() { return variant.id(); }
        @Override public Optional<String> plotKey() { return Optional.of(BlockVariantPlot.carriageKey(variant.id())); }
        @Override public Optional<String> dirtyKey() { return Optional.of(variant.id()); }
        @Override public Optional<String> snapshotKey() { return Optional.of(EditorPlotSnapshots.key(PlotCategory.CARRIAGES.id(), variant.id())); }
        @Override public PlotCategory plotCategory() { return PlotCategory.CARRIAGES; }
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return TemplateSidecars.carriageSidecars(variant.id()); }
        @Override public void invalidateSidecarCaches() {
            games.brennan.dungeontrain.editor.CarriageVariantBlocks.invalidate(variant.id());
            games.brennan.dungeontrain.editor.CarriageVariantPartsStore.invalidate(variant.id());
            games.brennan.dungeontrain.editor.CarriageVariantContentsAllowStore.invalidate(variant.id());
            ContainerContentsStore.invalidate(plotKey().orElseThrow());
        }
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.of(TemplateWeightStore.carriages()); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.CARRIAGE, "", variant.id()); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.CARRIAGE; }
        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            CarriagePlotEditor.get().stampPlot(level, this, dims);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            CarriagePlotEditor.get().enter(player, this, onTop, stamp, inside);
        }
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            // The variant's own box — `/dt reset default` on the portal corridor is asking for a
            // 13-long shipped template, not a carriage-sized one.
            return CarriageTemplateStore.getBundled(
                level, variant, CarriagePlacer.variantDims(variant, dims));
        }
        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return CarriageEditor.plotOrigin(variant, dims);
        }
        @Override public Vec3i plotSize(CarriageDims dims) {
            // The plot's own box: longer than a carriage for the portal corridor, which runs past
            // its slot into the cart between a portal's pair. See CarriageEditor.plotDims.
            CarriageDims box = CarriageEditor.plotDims(variant, dims);
            return new Vec3i(box.length(), box.height(), box.width());
        }
        @Override public void eraseEditorPlot(ServerLevel level, BlockPos origin, CarriageDims dims) {
            // Carriage hardcoded fallback leaves stale air patches that the
            // bundled stamp won't overwrite — explicit eraseAt before the
            // bundled placeInWorld preserves /dt reset default's fidelity.
            CarriagePlacer.eraseAt(level, origin, CarriageEditor.plotDims(variant, dims));
        }
        @Override public void placeAt(ServerLevel level, BlockPos origin, CarriageDims dims, PlaceContext ctx) {
            CarriagePlacer.placeAt(level, origin, variant, dims);
        }
    }

    record Contents(CarriageContents contents) implements Template {
        public Contents {
            Objects.requireNonNull(contents, "contents");
        }

        @Override
        public String id() {
            return contents.id();
        }

        @Override
        public TemplateKind kind() {
            return TemplateKind.CONTENTS;
        }

        @Override
        public Optional<TemplateType> type() {
            if (contents instanceof CarriageContents.Builtin builtin) {
                return Optional.of(builtin.type());
            }
            return Optional.empty();
        }

        @Override
        public boolean isBuiltin() {
            return contents.isBuiltin();
        }

        @Override
        public boolean canPromote() {
            // Contents write-through happens inside CarriageContentsEditor.save
            // when devmode is on — there is no separate bundled tier to promote.
            return false;
        }

        @Override public TemplateStore<Contents> store() { return CarriageContentsStore.adapter(); }
        @Override public TemplateRegistry<Contents> registry() { return CarriageContentsRegistry.adapter(); }

        @Override public int weight() { return CarriageContentsWeights.current().weightFor(contents.id()); }
        @Override public TemplateGate gate() { return CarriageContentsWeights.current().gateFor(contents.id()); }
        @Override public String stageId() { String s = CarriageContentsWeights.current().stageIdFor(contents.id()); return s == null ? "" : s; }
        @Override public String variantName() { return contents.id(); }
        @Override public Optional<String> plotKey() { return Optional.of(BlockVariantPlot.contentsKey(contents.id())); }
        @Override public Optional<String> dirtyKey() { return Optional.of(contents.id()); }
        @Override public Optional<String> snapshotKey() { return Optional.of(EditorPlotSnapshots.key(PlotCategory.CONTENTS.id(), contents.id())); }
        @Override public PlotCategory plotCategory() { return PlotCategory.CONTENTS; }
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return TemplateSidecars.contentsSidecars(contents.id()); }
        @Override public void invalidateSidecarCaches() {
            games.brennan.dungeontrain.editor.CarriageContentsVariantBlocks.invalidate(contents.id());
            ContainerContentsStore.invalidate(plotKey().orElseThrow());
        }
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.of(TemplateWeightStore.contents()); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.CONTENTS, "", contents.id()); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.CONTENTS; }
        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            CarriageContentsEditor.stampPlot(level, contents, dims);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            // Under the contents' natural shell (null): the corridor for the portal contents, a
            // standard carriage for everything else.
            CarriageContentsEditor.enter(player, contents, null, onTop, stamp, inside);
        }
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            // Contents have no separate bundled tier — write-through happens
            // inside CarriageContentsEditor.save when devmode is on. Mirrors
            // the canPromote() = false semantics.
            return Optional.empty();
        }
        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return CarriageContentsEditor.plotOrigin(contents, dims);
        }
        @Override public Vec3i plotSize(CarriageDims dims) {
            // The plot's own box, not the carriage's: the portal contents (and its sub-variants) are
            // authored in the corridor, which is longer. Sized as a carriage, the corridor's tail
            // read as strays, and an erase of the plot left it standing.
            CarriageDims box = CarriageContentsEditor.plotDims(contents, dims);
            return new Vec3i(box.length(), box.height(), box.width());
        }
        @Override public void placeAt(ServerLevel level, BlockPos origin, CarriageDims dims, PlaceContext ctx) {
            CarriageContentsPlacer.placeAt(level, origin, contents, dims);
        }
    }

    /**
     * A carriage saved whole — shell and interior in one template, rather than the
     * {@link Carriage} / {@link Contents} pair the spawn pool rolls against each other. The Whole
     * section's <b>Room</b> kind.
     *
     * <p>Authored in the Train Builder or on its editor plot ({@code WholeCarriageEditor}), shipped
     * bundled or saved to the user tier, weighted in {@link WholeWeights} under
     * {@link WholeKind#ROOM}, and stamped into a train slot by {@code WholeCarriageSelection}
     * whenever the carriage roll lands on the {@code whole} shell entry.</p>
     */
    record WholeCarriage(games.brennan.dungeontrain.train.WholeCarriage wholeCarriage) implements Template {
        public WholeCarriage {
            Objects.requireNonNull(wholeCarriage, "wholeCarriage");
        }

        @Override
        public String id() {
            return wholeCarriage.id();
        }

        @Override
        public String displayName() {
            return "whole room / " + wholeCarriage.id();
        }

        @Override
        public TemplateKind kind() {
            return TemplateKind.WHOLE_CARRIAGE;
        }

        @Override
        public boolean isBuiltin() {
            return WholeCarriageRegistry.isBundled(wholeCarriage.id());
        }

        @Override
        public boolean canPromote() {
            return WholeCarriageTemplateStore.sourceTreeAvailable();
        }

        @Override public TemplateStore<WholeCarriage> store() { return WholeCarriageTemplateStore.adapter(); }
        @Override public TemplateRegistry<WholeCarriage> registry() { return WholeCarriageRegistry.adapter(); }

        @Override public int weight() { return WholeWeights.weightFor(WholeKind.ROOM, wholeCarriage.id()); }
        @Override public TemplateGate gate() { return WholeWeights.gateFor(WholeKind.ROOM, wholeCarriage.id()); }
        @Override public String stageId() { String s = WholeWeights.stageIdFor(WholeKind.ROOM, wholeCarriage.id()); return s == null ? "" : s; }
        @Override public String variantName() { return wholeCarriage.id(); }
        @Override public Optional<String> plotKey() { return Optional.of(BlockVariantPlot.wholeKey(WholeKind.ROOM, id())); }
        @Override public Optional<String> dirtyKey() { return Optional.of(id()); }
        @Override public Optional<String> snapshotKey() { return Optional.of(WholeCarriageEditor.snapshotKey(WholeKind.ROOM, id())); }
        @Override public PlotCategory plotCategory() { return PlotCategory.WHOLE; }
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return TemplateSidecars.wholeSidecars(WholeKind.ROOM, id()); }
        @Override public void invalidateSidecarCaches() {
            games.brennan.dungeontrain.editor.WholeVariantBlocks.invalidate(WholeKind.ROOM, id());
            ContainerContentsStore.invalidate(plotKey().orElseThrow());
        }
        /** Whole weights live in WholeWeights but travel nowhere: neither the relay document nor a copy carries them. */
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.empty(); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.WHOLE, "", id()); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.WHOLE; }
        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            WholePlotEditor.room().stampPlot(level, this, dims);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            WholePlotEditor.room().enter(player, this, onTop, stamp, inside);
        }
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            return WholeCarriageTemplateStore.getBundled(level, wholeCarriage, dims);
        }
        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return WholePlotEditor.room().origin(this, dims);
        }
        @Override public Vec3i plotSize(CarriageDims dims) {
            return new Vec3i(dims.length(), dims.height(), dims.width());
        }
        @Override public void eraseEditorPlot(ServerLevel level, BlockPos origin, CarriageDims dims) {
            CarriagePlacer.eraseAt(level, origin, dims);
        }
        @Override public void placeAt(ServerLevel level, BlockPos origin, CarriageDims dims, PlaceContext ctx) {
            WholeCarriagePlacer.placeAt(level, origin, wholeCarriage, dims);
        }
    }

    /**
     * A whole run of carriages saved as one template — the Whole section's <b>Group</b> kind.
     *
     * <p>Its footprint holds its carriage count ({@code sizeX / dims.length()}), so a group is only
     * ever offered to a world whose {@code groupSize} matches; see
     * {@link CarriageGroupTemplateStore}. Weighted in {@link WholeWeights} under
     * {@link WholeKind#GROUP} and stamped over an entire carriage group by
     * {@code WholeGroupSelection} when the group lottery lands.</p>
     */
    /**
     * A whole half carriage ({@link games.brennan.dungeontrain.train.WholeKind#HALF}): shell and
     * interior at the Half box. Everything {@link WholeCarriage} is, one row over — its own store,
     * registry and weights file, the same plot editor.
     */
    record WholeHalf(games.brennan.dungeontrain.train.WholeCarriage wholeCarriage) implements Template {
        public WholeHalf {
            Objects.requireNonNull(wholeCarriage, "wholeCarriage");
        }
        @Override public String id() { return wholeCarriage.id(); }
        @Override public String displayName() { return "whole half / " + wholeCarriage.id(); }
        @Override public TemplateKind kind() { return TemplateKind.WHOLE_HALF; }
        @Override public boolean isBuiltin() {
            return games.brennan.dungeontrain.train.WholeHalfRegistry.isBundled(wholeCarriage.id());
        }
        @Override public boolean canPromote() {
            return games.brennan.dungeontrain.editor.WholeHalfTemplateStore.sourceTreeAvailable();
        }
        @Override public TemplateStore<WholeHalf> store() {
            return games.brennan.dungeontrain.editor.WholeHalfTemplateStore.adapter();
        }
        @Override public TemplateRegistry<WholeHalf> registry() {
            return games.brennan.dungeontrain.train.WholeHalfRegistry.adapter();
        }
        @Override public int weight() { return WholeWeights.weightFor(WholeKind.HALF, wholeCarriage.id()); }
        @Override public TemplateGate gate() { return WholeWeights.gateFor(WholeKind.HALF, wholeCarriage.id()); }
        @Override public String stageId() { String s = WholeWeights.stageIdFor(WholeKind.HALF, wholeCarriage.id()); return s == null ? "" : s; }
        @Override public String variantName() { return wholeCarriage.id(); }
        @Override public Optional<String> plotKey() { return Optional.of(BlockVariantPlot.wholeKey(WholeKind.HALF, id())); }
        @Override public Optional<String> dirtyKey() { return Optional.of(id()); }
        @Override public Optional<String> snapshotKey() { return Optional.of(WholeCarriageEditor.snapshotKey(WholeKind.HALF, id())); }
        @Override public PlotCategory plotCategory() { return PlotCategory.WHOLE_HALF; }
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return TemplateSidecars.wholeSidecars(WholeKind.HALF, id()); }
        @Override public void invalidateSidecarCaches() {
            games.brennan.dungeontrain.editor.WholeVariantBlocks.invalidate(WholeKind.HALF, id());
            ContainerContentsStore.invalidate(plotKey().orElseThrow());
        }
        /** Whole weights live in WholeWeights but travel nowhere: neither the relay document nor a copy carries them. */
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.empty(); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.HALF, "", id()); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.WHOLE; }
        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            WholePlotEditor.half().stampPlot(level, this, dims);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            WholePlotEditor.half().enter(player, this, onTop, stamp, inside);
        }
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            return games.brennan.dungeontrain.editor.WholeHalfTemplateStore.getBundled(level, wholeCarriage, dims);
        }
        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return WholePlotEditor.half().origin(this, dims);
        }
        @Override public Vec3i plotSize(CarriageDims dims) {
            return WholeCarriageEditor.plotSize(WholeKind.HALF, dims);
        }
        @Override public void eraseEditorPlot(ServerLevel level, BlockPos origin, CarriageDims dims) {
            CarriagePlacer.eraseAt(level, origin, games.brennan.dungeontrain.editor.WholeHalfTemplateStore.halfDims(dims));
        }
        @Override public void placeAt(ServerLevel level, BlockPos origin, CarriageDims dims, PlaceContext ctx) {
            WholeCarriagePlacer.placeHalfAt(level, origin, wholeCarriage, dims);
        }
    }

    record CarriageGroup(games.brennan.dungeontrain.train.CarriageGroup group) implements Template {
        public CarriageGroup {
            Objects.requireNonNull(group, "group");
        }

        @Override
        public String id() {
            return group.id();
        }

        @Override
        public String displayName() {
            return "whole group / " + group.id();
        }

        @Override
        public TemplateKind kind() {
            return TemplateKind.CARRIAGE_GROUP;
        }

        @Override
        public boolean isBuiltin() {
            return CarriageGroupRegistry.isBundled(group.id());
        }

        @Override
        public boolean canPromote() {
            return CarriageGroupTemplateStore.sourceTreeAvailable();
        }

        @Override public TemplateStore<CarriageGroup> store() { return CarriageGroupTemplateStore.adapter(); }
        @Override public TemplateRegistry<CarriageGroup> registry() { return CarriageGroupRegistry.adapter(); }

        @Override public int weight() { return WholeWeights.weightFor(WholeKind.GROUP, group.id()); }
        @Override public TemplateGate gate() { return WholeWeights.gateFor(WholeKind.GROUP, group.id()); }
        @Override public String stageId() { String s = WholeWeights.stageIdFor(WholeKind.GROUP, group.id()); return s == null ? "" : s; }
        @Override public String variantName() { return group.id(); }
        @Override public Optional<String> plotKey() { return Optional.of(BlockVariantPlot.wholeKey(WholeKind.GROUP, id())); }
        @Override public Optional<String> dirtyKey() { return Optional.of(id()); }
        @Override public Optional<String> snapshotKey() { return Optional.of(WholeCarriageEditor.snapshotKey(WholeKind.GROUP, id())); }
        @Override public PlotCategory plotCategory() { return PlotCategory.WHOLE_GROUP; }
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return TemplateSidecars.wholeSidecars(WholeKind.GROUP, id()); }
        @Override public void invalidateSidecarCaches() {
            games.brennan.dungeontrain.editor.WholeVariantBlocks.invalidate(WholeKind.GROUP, id());
            ContainerContentsStore.invalidate(plotKey().orElseThrow());
        }
        /** Whole weights live in WholeWeights but travel nowhere: neither the relay document nor a copy carries them. */
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.empty(); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.GROUP, "", id()); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.WHOLE; }
        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            WholePlotEditor.group().stampPlot(level, this, dims);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            WholePlotEditor.group().enter(player, this, onTop, stamp, inside);
        }
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            return CarriageGroupTemplateStore.getBundled(level, group, dims, WholeCarriageEditor.groupSize());
        }
        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return WholePlotEditor.group().origin(this, dims);
        }
        @Override public Vec3i plotSize(CarriageDims dims) {
            return CarriageGroupPlacer.sizeOf(dims, WholeCarriageEditor.groupSize());
        }
        @Override public void eraseEditorPlot(ServerLevel level, BlockPos origin, CarriageDims dims) {
            CarriageGroupPlacer.eraseAt(level, origin, dims, WholeCarriageEditor.groupSize());
        }
        @Override public void placeAt(ServerLevel level, BlockPos origin, CarriageDims dims, PlaceContext ctx) {
            CarriageGroupPlacer.placeAt(level, origin, group, dims, WholeCarriageEditor.groupSize());
        }
    }

    /**
     * Carriage shell part (FLOOR / WALLS / ROOF / DOORS) keyed by name.
     * {@code id()} is {@code part_<kind>} for command dispatch;
     * {@code displayName()} is {@code part / <kind> / <name>} so the HUD
     * shows the part variant the player is standing on.
     *
     * <p>Phase 1 introduces this record into the sealed hierarchy so parts
     * are first-class templates. Existing part dispatch in
     * {@code CarriagePartEditor} continues to take {@code (kind, name)}
     * arguments directly — Phase 2 collapses it onto the unified Template
     * shape.</p>
     */
    record Part(CarriagePartKind partKind, String name) implements Template {
        public Part {
            Objects.requireNonNull(partKind, "partKind");
            Objects.requireNonNull(name, "name");
        }

        public Part(CarriagePartKind partKind) { this(partKind, TrackKind.DEFAULT_NAME); }

        @Override
        public String id() {
            return "part_" + partKind.id();
        }

        @Override
        public String displayName() {
            return "part / " + partKind.id() + " / " + name;
        }

        @Override
        public TemplateKind kind() {
            return TemplateKind.PART;
        }

        @Override
        public Optional<TemplateType> type() {
            return Optional.of(partKind);
        }

        @Override
        public boolean isBuiltin() {
            // Parts have no shipped bundled tier today — every part exists
            // as a user-authored template under config/dungeontrain/user/parts/.
            return false;
        }

        @Override
        public boolean canPromote() {
            // CarriagePartTemplateStore.promote(kind, name) exists and is
            // wired in dev mode — Phase 2 surfaces it through SaveCommand.
            return true;
        }

        @Override public TemplateStore<Part> store() { return CarriagePartTemplateStore.adapter(new CarriagePartTemplateId(partKind, name)); }
        @Override public TemplateRegistry<Part> registry() { return CarriagePartRegistry.adapter(new CarriagePartTemplateId(partKind, name)); }

        @Override public int weight() {
            // Parts have no weight pool today — VariantOverlayRenderer
            // handles parts via its own synthetic status path and never
            // calls Template.weight() on a Part. Keep the sentinel so
            // future callers don't NPE.
            return EditorStatusPacket.NO_WEIGHT;
        }
        @Override public String variantName() { return name; }
        @Override public Optional<String> plotKey() { return Optional.of(BlockVariantPlot.partKey(partKind, name)); }
        /** Part plots are not in the dirty scan. */
        @Override public Optional<String> dirtyKey() { return Optional.empty(); }
        @Override public Optional<String> snapshotKey() { return Optional.empty(); }
        @Override public PlotCategory plotCategory() { return PlotCategory.PARTS; }
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return TemplateSidecars.partSidecars(partKind, name); }
        @Override public void invalidateSidecarCaches() {
            games.brennan.dungeontrain.editor.CarriagePartVariantBlocks.invalidate(partKind, name);
            ContainerContentsStore.invalidate(plotKey().orElseThrow());
        }
        /** Parts are weighted inside the carriage's own .parts.json — no entry of their own. */
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.empty(); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.PART, partKind.id(), name); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.PART; }
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            // Parts have no shipped bundled tier today — every part exists
            // as a user-authored template under config/dungeontrain/user/parts/.
            return Optional.empty();
        }
        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return CarriagePartEditor.plotOrigin(new CarriagePartTemplateId(partKind, name), dims);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            // The part editor decides the stamp itself (a walk into the plot you stand in keeps its
            // edits; an un-hide restamps the whole grid), and a part has no doorway.
            CarriagePartEditor.enter(player, partKind, name, onTop);
        }
        @Override public Vec3i plotSize(CarriageDims dims) {
            return partKind.dims(dims);
        }
        @Override public void placeAt(ServerLevel level, BlockPos origin, CarriageDims dims, PlaceContext ctx) {
            // Editor plot stamp (permanent world blocks, no Sable lift): relight through the light engine.
            CarriagePartPlacer.placeAt(level, origin, partKind, name, dims, ctx.seed(), ctx.carriageIndex(), /*relight*/ true);
        }
    }

    /**
     * Track-tile variant. {@code id()} is the bare {@code "track"} kind
     * tag for command dispatch; {@code displayName()} is
     * {@code track / <name>} so the HUD shows the variant the player is
     * standing on.
     */
    record Track(String name) implements TrackSide {
        public Track {
            Objects.requireNonNull(name, "name");
        }

        public Track() { this(TrackKind.DEFAULT_NAME); }

        @Override
        public String id() {
            return "track";
        }

        @Override
        public String displayName() {
            return "track / " + name;
        }

        @Override
        public TemplateKind kind() {
            return TemplateKind.TRACK;
        }

        @Override
        public boolean isBuiltin() {
            return TrackKind.DEFAULT_NAME.equals(name);
        }

        @Override
        public boolean canPromote() {
            return true;
        }

        @Override public TemplateStore<Track> store() { return TrackTemplateStore.adapter(); }
        @Override public TemplateRegistry<Track> registry() { return TrackVariantRegistry.adapterForTrack(); }

        @Override public int weight() { return TrackVariantWeights.weightFor(TrackKind.TILE, name); }
        @Override public TemplateGate gate() { return TrackVariantWeights.gateFor(TrackKind.TILE, name); }
        @Override public String stageId() { String s = TrackVariantWeights.stageIdFor(TrackKind.TILE, name); return s == null ? "" : s; }
        @Override public String variantName() { return name; }
        @Override public Optional<TrackKind> trackKind() { return Optional.of(TrackKind.TILE); }
        @Override public TrackSide withName(String other) { return new Track(other); }
        @Override public Optional<String> plotKey() { return Optional.of(BlockVariantPlot.trackKey(TrackKind.TILE, name)); }
        @Override public Optional<String> dirtyKey() { return Optional.of("track." + name); }
        @Override public Optional<String> snapshotKey() { return Optional.of(EditorPlotSnapshots.key(PlotCategory.TRACKS.id(), "track:" + name)); }
        @Override public PlotCategory plotCategory() { return PlotCategory.TRACKS; }
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return TemplateSidecars.trackSideSidecars(TrackKind.TILE, name); }
        @Override public void invalidateSidecarCaches() {
            games.brennan.dungeontrain.track.variant.TrackVariantBlocks.invalidate(TrackKind.TILE, name);
            ContainerContentsStore.invalidate(plotKey().orElseThrow());
        }
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.of(TemplateWeightStore.trackSide(TrackKind.TILE)); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.TRACK, "", name); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.TRACK_SIDE; }
        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            // This tile's own plot, not the whole row — the category fill lists every named tile,
            // and /dt reset on a named tile should leave the others' unsaved edits alone.
            TrackSideEditors.tile().stampPlot(level, this, dims);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            TrackSideEditors.tile().enter(player, this, onTop, stamp, inside);
        }
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            return TrackTemplateStore.getBundled(level, dims);
        }
        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            // This tile's own slot — every named tile past the default stacks along +Z.
            return TrackSideEditors.tile().origin(this, dims);
        }
        @Override public Vec3i plotSize(CarriageDims dims) {
            return new Vec3i(TrackPlacer.TILE_LENGTH, TrackPlacer.HEIGHT, dims.width());
        }
    }

    /**
     * Pillar section + variant name. {@code id()} is
     * {@code pillar_<section>} for command dispatch; {@code displayName()}
     * is {@code pillar / <section> / <name>}.
     */
    record Pillar(PillarSection section, String name) implements TrackSide {
        public Pillar {
            Objects.requireNonNull(section, "section");
            Objects.requireNonNull(name, "name");
        }

        public Pillar(PillarSection section) { this(section, TrackKind.DEFAULT_NAME); }

        @Override
        public String id() {
            return "pillar_" + section.id();
        }

        @Override
        public String displayName() {
            return "pillar / " + section.id() + " / " + name;
        }

        @Override
        public TemplateKind kind() {
            return TemplateKind.PILLAR;
        }

        @Override
        public Optional<TemplateType> type() {
            return Optional.of(section);
        }

        @Override
        public boolean isBuiltin() {
            return TrackKind.DEFAULT_NAME.equals(name);
        }

        @Override
        public boolean canPromote() {
            return true;
        }

        @Override public TemplateStore<Pillar> store() { return PillarTemplateStore.adapter(new PillarTemplateId(section, name)); }
        @Override public TemplateRegistry<Pillar> registry() { return TrackVariantRegistry.adapterForPillar(new PillarTemplateId(section, name)); }

        @Override public int weight() {
            return TrackVariantWeights.weightFor(TrackPlotLocator.pillarKind(section), name);
        }
        @Override public TemplateGate gate() {
            return TrackVariantWeights.gateFor(TrackPlotLocator.pillarKind(section), name);
        }
        @Override public String stageId() {
            String s = TrackVariantWeights.stageIdFor(TrackPlotLocator.pillarKind(section), name);
            return s == null ? "" : s;
        }
        @Override public String variantName() { return name; }
        @Override public Optional<TrackKind> trackKind() { return Optional.of(TrackPlotLocator.pillarKind(section)); }
        @Override public TrackSide withName(String other) { return new Pillar(section, other); }
        @Override public Optional<String> plotKey() { return Optional.of(BlockVariantPlot.trackKey(TrackPlotLocator.pillarKind(section), name)); }
        @Override public Optional<String> dirtyKey() { return Optional.of(id() + "." + name); }
        @Override public Optional<String> snapshotKey() { return Optional.of(EditorPlotSnapshots.key(PlotCategory.TRACKS.id(), id() + ":" + name)); }
        @Override public PlotCategory plotCategory() { return PlotCategory.TRACKS; }
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return TemplateSidecars.trackSideSidecars(TrackPlotLocator.pillarKind(section), name); }
        @Override public void invalidateSidecarCaches() {
            games.brennan.dungeontrain.track.variant.TrackVariantBlocks.invalidate(TrackPlotLocator.pillarKind(section), name);
            ContainerContentsStore.invalidate(plotKey().orElseThrow());
        }
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.of(TemplateWeightStore.trackSide(TrackPlotLocator.pillarKind(section))); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.PILLAR, section.id(), name); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.TRACK_SIDE; }
        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            // Pre-Phase-4 this dropped `name` and re-stamped every variant for
            // the section via the (section, dims) overload. Now stamps just
            // this variant's plot using the named (section, name, dims) form
            // — fixes a silent bug where /dt reset on a custom pillar variant
            // would re-stamp every default-named plot instead.
            TrackSideEditors.pillar(section).stampPlot(level, this, dims);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            TrackSideEditors.pillar(section).enter(player, this, onTop, stamp, inside);
        }
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            return PillarTemplateStore.getBundled(level, section, dims);
        }
        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return TrackSideEditors.pillar(section).origin(this, dims);
        }
        @Override public Vec3i plotSize(CarriageDims dims) {
            return new Vec3i(1, section.height(), dims.width());
        }
    }

    /**
     * Pillar adjunct + variant name. {@code id()} is
     * {@code adjunct_<id>} for command dispatch (matching the token format
     * already accepted by {@code EditorCommand.tryParseAdjunct});
     * {@code displayName()} is {@code <adjunct-id> / <name>} so the HUD
     * shows {@code Tracks / stairs / default} when standing in the
     * stairs default plot.
     */
    record Adjunct(PillarAdjunct adjunct, String name) implements TrackSide {
        public Adjunct {
            Objects.requireNonNull(adjunct, "adjunct");
            Objects.requireNonNull(name, "name");
        }

        public Adjunct(PillarAdjunct adjunct) { this(adjunct, TrackKind.DEFAULT_NAME); }

        @Override
        public String id() {
            return "adjunct_" + adjunct.id();
        }

        @Override
        public String displayName() {
            return adjunct.id() + " / " + name;
        }

        @Override
        public TemplateKind kind() {
            return adjunct.kind();
        }

        @Override
        public Optional<TemplateType> type() {
            return Optional.of(adjunct);
        }

        @Override
        public boolean isBuiltin() {
            return TrackKind.DEFAULT_NAME.equals(name);
        }

        @Override
        public boolean canPromote() {
            return true;
        }

        @Override public TemplateStore<Adjunct> store() { return PillarTemplateStore.adapterForAdjunct(new PillarAdjunctTemplateId(adjunct, name)); }
        @Override public TemplateRegistry<Adjunct> registry() { return TrackVariantRegistry.adapterForAdjunct(new PillarAdjunctTemplateId(adjunct, name)); }

        @Override public int weight() {
            return TrackVariantWeights.weightFor(PillarTemplateStore.adjunctKind(adjunct), name);
        }
        @Override public TemplateGate gate() {
            return TrackVariantWeights.gateFor(PillarTemplateStore.adjunctKind(adjunct), name);
        }
        @Override public String stageId() {
            String s = TrackVariantWeights.stageIdFor(PillarTemplateStore.adjunctKind(adjunct), name);
            return s == null ? "" : s;
        }
        @Override public String variantName() { return name; }
        @Override public Optional<TrackKind> trackKind() { return Optional.of(PillarTemplateStore.adjunctKind(adjunct)); }
        @Override public TrackSide withName(String other) { return new Adjunct(adjunct, other); }
        @Override public void resetEditorPlot(ServerLevel level, CarriageDims dims) {
            // A platform's Reset also drops an unsaved resize, as a dimensional room's does.
            if (adjunct == PillarAdjunct.STAIRS_PLATFORM) {
                games.brennan.dungeontrain.editor.StairsPlatformEditor.resetToSaved(level, name, dims);
            } else {
                restampPlot(level, dims);
            }
        }
        @Override public Optional<String> plotKey() { return Optional.of(BlockVariantPlot.trackKey(PillarTemplateStore.adjunctKind(adjunct), name)); }
        @Override public Optional<String> dirtyKey() { return Optional.of(id() + "." + name); }
        @Override public Optional<String> snapshotKey() { return Optional.of(EditorPlotSnapshots.key(PlotCategory.TRACKS.id(), id() + ":" + name)); }
        @Override public PlotCategory plotCategory() { return PlotCategory.TRACKS; }
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return TemplateSidecars.trackSideSidecars(PillarTemplateStore.adjunctKind(adjunct), name); }
        @Override public void invalidateSidecarCaches() {
            games.brennan.dungeontrain.track.variant.TrackVariantBlocks.invalidate(PillarTemplateStore.adjunctKind(adjunct), name);
            ContainerContentsStore.invalidate(plotKey().orElseThrow());
        }
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.of(TemplateWeightStore.trackSide(PillarTemplateStore.adjunctKind(adjunct))); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.ADJUNCT, adjunct.id(), name); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.TRACK_SIDE; }
        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            // This variant's plot only — the same per-name form Pillar and Tunnel use.
            TrackSideEditors.adjunct(adjunct).stampPlot(level, this, dims);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            TrackSideEditors.adjunct(adjunct).enter(player, this, onTop, stamp, inside);
        }
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            return PillarTemplateStore.getBundledAdjunct(level, adjunct);
        }
        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return TrackSideEditors.adjunct(adjunct).origin(this, dims);
        }
        /** The variant's own size — a stairs platform is as big as its author made it. */
        @Override public Vec3i plotSize(CarriageDims dims) {
            return games.brennan.dungeontrain.editor.TrackSidePlots.footprint(
                PillarTemplateStore.adjunctKind(adjunct), name, dims);
        }
    }

    /**
     * Tunnel kind + variant name. {@code id()} is
     * {@code tunnel_<variant>} for command dispatch; {@code displayName()}
     * is {@code tunnel / <variant> / <name>}.
     */
    record Tunnel(TunnelVariant variant, String name) implements TrackSide {
        public Tunnel {
            Objects.requireNonNull(variant, "variant");
            Objects.requireNonNull(name, "name");
        }

        public Tunnel(TunnelVariant variant) { this(variant, TrackKind.DEFAULT_NAME); }

        @Override
        public String id() {
            return "tunnel_" + variant.name().toLowerCase(Locale.ROOT);
        }

        @Override
        public String displayName() {
            return "tunnel / " + variant.name().toLowerCase(Locale.ROOT) + " / " + name;
        }

        @Override
        public TemplateKind kind() {
            return TemplateKind.TUNNEL;
        }

        @Override
        public Optional<TemplateType> type() {
            return Optional.of(variant);
        }

        @Override
        public boolean isBuiltin() {
            return TrackKind.DEFAULT_NAME.equals(name);
        }

        @Override
        public boolean canPromote() {
            // Tunnel templates have no bundled tier today.
            return false;
        }

        @Override public TemplateStore<Tunnel> store() { return TunnelTemplateStore.adapter(new TunnelTemplateId(variant, name)); }
        @Override public TemplateRegistry<Tunnel> registry() { return TrackVariantRegistry.adapterForTunnel(new TunnelTemplateId(variant, name)); }

        @Override public int weight() {
            return TrackVariantWeights.weightFor(TrackPlotLocator.tunnelKind(variant), name);
        }
        @Override public TemplateGate gate() {
            return TrackVariantWeights.gateFor(TrackPlotLocator.tunnelKind(variant), name);
        }
        @Override public String stageId() {
            String s = TrackVariantWeights.stageIdFor(TrackPlotLocator.tunnelKind(variant), name);
            return s == null ? "" : s;
        }
        @Override public String variantName() { return name; }
        @Override public Optional<TrackKind> trackKind() { return Optional.of(TrackPlotLocator.tunnelKind(variant)); }
        @Override public TrackSide withName(String other) { return new Tunnel(variant, other); }
        @Override public Optional<String> plotKey() { return Optional.of(BlockVariantPlot.trackKey(TrackPlotLocator.tunnelKind(variant), name)); }
        @Override public Optional<String> dirtyKey() { return Optional.of(id() + "." + name); }
        @Override public Optional<String> snapshotKey() { return Optional.of(EditorPlotSnapshots.key(PlotCategory.TRACKS.id(), id() + ":" + name)); }
        @Override public PlotCategory plotCategory() { return PlotCategory.TRACKS; }
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return TemplateSidecars.trackSideSidecars(TrackPlotLocator.tunnelKind(variant), name); }
        @Override public void invalidateSidecarCaches() {
            games.brennan.dungeontrain.track.variant.TrackVariantBlocks.invalidate(TrackPlotLocator.tunnelKind(variant), name);
            ContainerContentsStore.invalidate(plotKey().orElseThrow());
        }
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.of(TemplateWeightStore.trackSide(TrackPlotLocator.tunnelKind(variant))); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.TUNNEL, variant.name().toLowerCase(Locale.ROOT), name); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.TRACK_SIDE; }
        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            // Pre-Phase-4 this dropped `name` and re-stamped every variant for
            // the tunnel kind via the (variant) overload. Now stamps just
            // this variant's plot using the named (variant, name) form
            // — fixes the same silent bug as Pillar.restampPlot.
            TrackSideEditors.tunnel(variant).stampPlot(level, this, dims);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            TrackSideEditors.tunnel(variant).enter(player, this, onTop, stamp, inside);
        }
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            // Tunnel templates have no bundled tier today.
            return Optional.empty();
        }
        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return TrackSideEditors.tunnel(variant).origin(this, dims);
        }
        @Override public Vec3i plotSize(CarriageDims dims) {
            return new Vec3i(TunnelPlacer.LENGTH, TunnelPlacer.HEIGHT, TunnelPlacer.WIDTH);
        }
        @Override public void placeAt(ServerLevel level, BlockPos origin, CarriageDims dims, PlaceContext ctx) {
            // Section vs portal pick the matching placer; portal also honours
            // the mirror flag so the exit orientation lands correctly.
            if (variant == TunnelVariant.SECTION) {
                TunnelPlacer.placeSectionNamed(level, origin, name);
            } else {
                TunnelPlacer.placePortalNamed(level, origin, ctx.mirrorX(), name);
            }
        }
    }

    /**
     * A portal's pocket room — the space between a portal group's two twin corridors, which is the
     * one piece of a portal that is not carriage-shaped and so gets its own editor category rather
     * than living under Carriages like {@code portal} and {@code portal_middle} do.
     *
     * <p>The only template whose <b>length is the author's to choose</b>: height and width are
     * pinned by the corridor mouth, but the length is the distance walked underneath, which is the
     * whole point of the portal. {@link #plotSize} reads it back from
     * {@link PortalRoomSizes}.</p>
     */
    record PortalRoom(String name) implements TrackSide {
        public PortalRoom {
            Objects.requireNonNull(name, "name");
        }

        public PortalRoom() { this(TrackKind.DEFAULT_NAME); }

        @Override public String id() { return "portal_room"; }

        @Override public String displayName() { return "dimensional carriage / " + name; }

        @Override public TemplateKind kind() { return TemplateKind.PORTAL_ROOM; }

        @Override public boolean isBuiltin() { return TrackKind.DEFAULT_NAME.equals(name); }

        @Override public boolean canPromote() {
            // No bundled tier today — the built-in room is code, not an nbt.
            return false;
        }

        @Override public TemplateStore<PortalRoom> store() { return PortalRoomTemplateStore.adapter(); }
        @Override public TemplateRegistry<PortalRoom> registry() { return TrackVariantRegistry.adapterForPortalRoom(); }

        @Override public int weight() {
            return TrackVariantWeights.weightFor(TrackKind.PORTAL_ROOM, name);
        }
        @Override public TemplateGate gate() {
            return TrackVariantWeights.gateFor(TrackKind.PORTAL_ROOM, name);
        }
        @Override public String stageId() {
            String s = TrackVariantWeights.stageIdFor(TrackKind.PORTAL_ROOM, name);
            return s == null ? "" : s;
        }
        @Override public String variantName() { return name; }
        @Override public Optional<TrackKind> trackKind() { return Optional.of(TrackKind.PORTAL_ROOM); }
        @Override public TrackSide withName(String other) { return new PortalRoom(other); }
        @Override public Optional<String> plotKey() { return Optional.of(BlockVariantPlot.trackKey(TrackKind.PORTAL_ROOM, name)); }
        @Override public Optional<String> dirtyKey() { return Optional.of("portal_room." + name); }
        @Override public Optional<String> snapshotKey() { return Optional.of(EditorPlotSnapshots.key(PlotCategory.PORTALS.id(), "portal_room:" + name)); }
        @Override public PlotCategory plotCategory() { return PlotCategory.PORTALS; }
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return TemplateSidecars.portalRoomSidecars(name); }
        @Override public void invalidateSidecarCaches() {
            games.brennan.dungeontrain.track.variant.TrackVariantBlocks.invalidate(TrackKind.PORTAL_ROOM, name);
            ContainerContentsStore.invalidate(plotKey().orElseThrow());
            games.brennan.dungeontrain.editor.PortalRoomContentsAllowStore.invalidate(name);
            games.brennan.dungeontrain.portal.PortalRoomCopiesVariant.invalidate(name);
        }
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.of(TemplateWeightStore.trackSide(TrackKind.PORTAL_ROOM)); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.PORTAL_ROOM, "", name); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.PORTAL_ROOM; }

        /**
         * Through {@link PortalRoomEditor#resetToSaved} rather than a bare restamp: a room's
         * footprint is the author's, so "back to what is on disk" has to put the <b>size</b> back
         * too. Every other kind's plot size is fixed in code and a restamp is the whole reset.
         */
        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            PortalRoomEditor.stampPlot(level, name, dims);
        }
        @Override public void resetEditorPlot(ServerLevel level, CarriageDims dims) {
            // Reset also reverts the room's size and forgets its resize memory — more than the
            // category fill's stamp from disk should ever do.
            PortalRoomEditor.resetToSaved(level, name, dims);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            PortalRoomEditor.enter(player, name, onTop, stamp, inside);
        }
        /** A walk stamps this room alone; {@link #enter} with {@code stamp} is the reload of every room. */
        @Override public void walkTo(ServerPlayer player, boolean onTop) { PortalRoomEditor.walkTo(player, name, onTop); }
        @Override public void enterInside(ServerPlayer player, EditorPlotArrival.Inside inside) { PortalRoomEditor.enterInside(player, name, inside); }
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            return Optional.empty();
        }
        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return PortalRoomEditor.plotOrigin(name, dims);
        }
        @Override public Vec3i plotSize(CarriageDims dims) {
            return PortalRoomSizes.sizeOf(name, dims);
        }
        @Override public void placeAt(ServerLevel level, BlockPos origin, CarriageDims dims, PlaceContext ctx) {
            PortalCarriageBuilder.stampRoomAt(level, origin, dims, name, plotSize(dims), /*relight*/ true);
        }
    }

    /**
     * A chunk frame — the one template that dresses a dimensional carriage room: the room's box plus
     * the one-block shell around it ({@link games.brennan.dungeontrain.portal.chunkframe.ChunkFrame}).
     *
     * <p>Named by name alone and browsed under Dimensions, like {@link PortalRoom}. It has no weight
     * of its own: a room weights the frames it draws from in its {@code .frames.json}.</p>
     */
    record ChunkFrame(String name) implements Template {
        public ChunkFrame {
            Objects.requireNonNull(name, "name");
        }

        @Override public String id() { return games.brennan.dungeontrain.editor.ChunkFrameEditor.MODEL_ID; }

        @Override public String displayName() { return "frame / " + name; }

        @Override public TemplateKind kind() { return TemplateKind.CHUNK_FRAME; }

        @Override public boolean isBuiltin() {
            return games.brennan.dungeontrain.portal.chunkframe.ChunkFrameStore.isBundled(name);
        }

        @Override public boolean canPromote() { return false; }

        @Override public TemplateStore<ChunkFrame> store() {
            return games.brennan.dungeontrain.editor.ChunkFrameTemplates.store();
        }
        @Override public TemplateRegistry<ChunkFrame> registry() {
            return games.brennan.dungeontrain.editor.ChunkFrameTemplates.registry();
        }

        @Override public int weight() { return games.brennan.dungeontrain.net.EditorStatusPacket.NO_WEIGHT; }

        @Override public String variantName() { return name; }
        @Override public Optional<String> plotKey() { return Optional.of(games.brennan.dungeontrain.editor.ChunkFramePlot.KEY_PREFIX + name); }
        @Override public Optional<String> dirtyKey() { return Optional.of(id() + "." + name); }
        @Override public Optional<String> snapshotKey() { return Optional.of(EditorPlotSnapshots.key(PlotCategory.CHUNK_FRAMES.id(), id() + ":" + name)); }
        @Override public PlotCategory plotCategory() { return PlotCategory.CHUNK_FRAMES; }
        /** Frames do not ride the relay; the containers store is the one sidecar a copy or a rename carries. */
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return TemplateSidecars.chunkFrameSidecars(name); }
        @Override public void invalidateSidecarCaches() {
            games.brennan.dungeontrain.portal.chunkframe.ChunkFrameVariants.clearCache();
            games.brennan.dungeontrain.portal.chunkframe.ChunkFrameMetaStore.clearCache();
            ContainerContentsStore.invalidate(plotKey().orElseThrow());
        }
        /** A frame has no weight of its own: a room weights the frames it draws from. */
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.empty(); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.CHUNK_FRAME, "", name); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.CHUNK_FRAME; }

        @Override public boolean hasBundledTier() { return isBuiltin(); }

        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            games.brennan.dungeontrain.editor.ChunkFrameEditor.restamp(level, name);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            ServerLevel overworld = player.getServer().overworld();
            if (stamp) {
                // The frame editor's own enter: registers the name, stamps from disk, lands on the roof.
                games.brennan.dungeontrain.editor.ChunkFrameEditor.enter(player, overworld, name, null);
            } else {
                games.brennan.dungeontrain.editor.ChunkFrameEditor.walkTo(player, overworld, name, !onTop);
            }
        }
        /** A frame's walk never restamps: the plot panel's Enter and Go here keep unsaved edits. */
        @Override public void walkTo(ServerPlayer player, boolean onTop) {
            games.brennan.dungeontrain.editor.EditorCategory.bringPlotForward(player, this);   // never an unstamped plot mid-fill
            enter(player, onTop, false, EditorPlotArrival.Inside.CENTRE);
        }
        @Override public void enterInside(ServerPlayer player, EditorPlotArrival.Inside inside) {
            games.brennan.dungeontrain.editor.EditorCategory.bringPlotForward(player, this);
            enter(player, false, false, inside);
        }

        /** The bundled frame as a structure — what {@code /dt reset default} puts back. */
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            return games.brennan.dungeontrain.portal.chunkframe.ChunkFrameStore.bundledStructure(level, name);
        }

        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return games.brennan.dungeontrain.editor.ChunkFrameEditor.registeredPlotOrigin(name);
        }

        @Override public Vec3i plotSize(CarriageDims dims) {
            return games.brennan.dungeontrain.editor.ChunkFrameEditor.plotSize(name);
        }
    }

    /**
     * A Lost City / WWOO building ({@link games.brennan.dungeontrain.building.Buildings}): one of DT's shipped
     * buildings, which an edit replaces in the player's worlds, or a new one, which joins the roster as built.
     *
     * <p>Named by name alone and browsed under the Buildings tab. A new building's weight is its sidecar's;
     * a shipped building has none of its own here — its weight is its structure-set entry.</p>
     */
    record Building(String name) implements Template {
        public Building {
            Objects.requireNonNull(name, "name");
        }

        @Override public String id() { return games.brennan.dungeontrain.building.Buildings.MODEL_ID; }

        @Override public String displayName() { return "building / " + name; }

        @Override public TemplateKind kind() { return TemplateKind.BUILDING; }

        @Override public boolean isBuiltin() {
            return games.brennan.dungeontrain.building.BuildingStore.isBundled(name);
        }

        @Override public boolean canPromote() { return false; }

        @Override public TemplateStore<Building> store() {
            return games.brennan.dungeontrain.editor.BuildingTemplates.store();
        }
        @Override public TemplateRegistry<Building> registry() {
            return games.brennan.dungeontrain.editor.BuildingTemplates.registry();
        }

        @Override public int weight() {
            return games.brennan.dungeontrain.building.BuildingStore.isShipped(name)
                ? games.brennan.dungeontrain.net.EditorStatusPacket.NO_WEIGHT
                : games.brennan.dungeontrain.building.BuildingMeta.load(name).weight();
        }

        @Override public String variantName() { return name; }
        /** A building's plot has no containers store. */
        @Override public Optional<String> plotKey() { return Optional.empty(); }
        @Override public Optional<String> dirtyKey() { return Optional.of(id() + "." + name); }
        @Override public Optional<String> snapshotKey() { return Optional.of(EditorPlotSnapshots.key(PlotCategory.BUILDINGS.id(), id() + ":" + name)); }
        @Override public PlotCategory plotCategory() { return PlotCategory.BUILDINGS; }
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return TemplateSidecars.buildingSidecars(name); }
        /** BuildingMeta reads its file on every load — nothing is cached to drop. */
        @Override public void invalidateSidecarCaches() { }
        /** A new building's weight is its sidecar's ({@code BuildingMeta}); a shipped one's is its structure-set entry. */
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.empty(); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.BUILDING, "", name); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.BUILDING; }

        @Override public boolean hasBundledTier() { return isBuiltin(); }

        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            games.brennan.dungeontrain.editor.BuildingEditor.restamp(level, name);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            ServerLevel overworld = player.getServer().overworld();
            if (stamp) {
                // The building editor's own enter: registers the name, stamps from disk, lands on the roof.
                games.brennan.dungeontrain.editor.BuildingEditor.enter(player, overworld, name, null);
            } else {
                games.brennan.dungeontrain.editor.BuildingEditor.walkTo(player, overworld, name, !onTop);
            }
        }
        /** A building's walk never restamps: the plot panel's Enter and Go here keep unsaved edits. */
        @Override public void walkTo(ServerPlayer player, boolean onTop) {
            games.brennan.dungeontrain.editor.EditorCategory.bringPlotForward(player, this);   // never an unstamped plot mid-fill
            enter(player, onTop, false, EditorPlotArrival.Inside.CENTRE);
        }
        @Override public void enterInside(ServerPlayer player, EditorPlotArrival.Inside inside) {
            games.brennan.dungeontrain.editor.EditorCategory.bringPlotForward(player, this);
            enter(player, false, false, inside);
        }

        /** The jar's building as a structure — what {@code /dt reset default} puts back. */
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            return games.brennan.dungeontrain.building.BuildingStore.readBundledTag(name).map(tag -> {
                StructureTemplate template = new StructureTemplate();
                template.load(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK), tag);
                return template;
            });
        }

        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return games.brennan.dungeontrain.editor.BuildingEditor.registeredPlotOrigin(name);
        }

        @Override public Vec3i plotSize(CarriageDims dims) {
            return games.brennan.dungeontrain.building.BuildingSizes.sizeOf(name);
        }
    }

    /**
     * An official Lost City building — Big Lost City's own ({@link games.brennan.dungeontrain.building.LostCityReferences}),
     * shown under the Buildings tab's <b>Lost City</b> type to look at. View-only: that mod is All Rights Reserved,
     * so its store refuses every write and its plot refuses every block change.
     */
    record LostCity(String name) implements Template {
        public LostCity {
            Objects.requireNonNull(name, "name");
        }

        @Override public String id() { return games.brennan.dungeontrain.editor.LostCityReferenceEditor.MODEL_ID; }

        @Override public String displayName() { return "lost city / " + name; }

        @Override public TemplateKind kind() { return TemplateKind.LOST_CITY; }

        @Override public boolean isBuiltin() { return true; }

        @Override public boolean canPromote() { return false; }

        @Override public TemplateStore<LostCity> store() {
            return games.brennan.dungeontrain.editor.LostCityTemplates.store();
        }
        @Override public TemplateRegistry<LostCity> registry() {
            return games.brennan.dungeontrain.editor.LostCityTemplates.registry();
        }

        @Override public int weight() { return games.brennan.dungeontrain.net.EditorStatusPacket.NO_WEIGHT; }

        @Override public String variantName() { return name; }
        /** View-only: no containers store, no dirty row, no baseline, no file of the player's. */
        @Override public Optional<String> plotKey() { return Optional.empty(); }
        @Override public Optional<String> dirtyKey() { return Optional.empty(); }
        @Override public Optional<String> snapshotKey() { return Optional.empty(); }
        @Override public PlotCategory plotCategory() { return PlotCategory.LOST_CITY; }
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return List.of(); }
        @Override public void invalidateSidecarCaches() { }
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.empty(); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.LOST_CITY, "", name); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.LOST_CITY; }

        @Override public boolean hasBundledTier() { return false; }

        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            games.brennan.dungeontrain.editor.LostCityReferenceEditor.stampPlot(level, name);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            // View-only: the plot is Big Lost City's own template, so there is nothing to restamp from.
            games.brennan.dungeontrain.editor.LostCityReferenceEditor.walkTo(player, player.getServer().overworld(), name, !onTop);
        }

        /** Never handed out: nothing may copy an official building's blocks. */
        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            return Optional.empty();
        }

        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return games.brennan.dungeontrain.editor.LostCityReferenceEditor.plotOrigin(name);
        }

        @Override public Vec3i plotSize(CarriageDims dims) {
            net.minecraft.server.MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
            return games.brennan.dungeontrain.building.LostCityReferences.sizeOf(server, name);
        }
    }

    /**
     * A relay build parked in the editor's <b>Workbench</b> — not yet a template of any kind.
     *
     * <p>Named by its staged id ({@link games.brennan.dungeontrain.editor.workbench.WorkbenchStagingStore}).
     * Its plot is wherever the world says it was placed ({@code DungeonTrainWorldData.workbenchPlotBox}):
     * the Workbench is the one category whose plots are placed rather than laid out, so this record
     * reads its origin from that record instead of computing it. It has no weight, no gate and no
     * bundled tier; a save re-captures the staged snapshot, and the only way out is a commit.</p>
     */
    record Staged(String stagedId) implements Template {
        public Staged {
            Objects.requireNonNull(stagedId, "stagedId");
        }

        @Override public String id() { return games.brennan.dungeontrain.editor.WorkbenchEditor.MODEL_ID; }

        @Override public String displayName() { return "workbench / " + stagedId; }

        @Override public TemplateKind kind() { return TemplateKind.STAGED; }

        @Override public boolean isBuiltin() { return false; }

        @Override public boolean canPromote() { return false; }

        @Override public TemplateStore<Staged> store() {
            return games.brennan.dungeontrain.editor.WorkbenchTemplates.store();
        }
        @Override public TemplateRegistry<Staged> registry() {
            return games.brennan.dungeontrain.editor.WorkbenchTemplates.registry();
        }

        @Override public int weight() { return games.brennan.dungeontrain.net.EditorStatusPacket.NO_WEIGHT; }

        @Override public String variantName() { return stagedId; }
        @Override public Optional<String> plotKey() { return Optional.of(games.brennan.dungeontrain.editor.workbench.WorkbenchVariantPlot.keyFor(stagedId)); }
        @Override public Optional<String> dirtyKey() { return Optional.of(stagedId); }
        @Override public Optional<String> snapshotKey() { return Optional.of(EditorPlotSnapshots.key(PlotCategory.WORKBENCH.id(), stagedId)); }
        @Override public PlotCategory plotCategory() { return PlotCategory.WORKBENCH; }
        /** A staged build's sidecars travel inside its staging document, not as files beside an .nbt. */
        @Override public List<TemplateSidecars.Sidecar> sidecars() { return List.of(); }
        @Override public void invalidateSidecarCaches() {
            games.brennan.dungeontrain.editor.workbench.WorkbenchVariantStore.invalidate(stagedId);
            ContainerContentsStore.invalidate(plotKey().orElseThrow());
        }
        @Override public Optional<TemplateWeightStore> weightStore() { return Optional.empty(); }
        @Override public EditorTemplateAddress address() { return new EditorTemplateAddress(EditorTemplateAddress.STAGED, "", stagedId); }
        @Override public EditorSaveAsKinds.Adapter saveAs() { return EditorSaveAsKinds.STAGED; }

        @Override public boolean hasBundledTier() { return false; }

        @Override public void restampPlot(ServerLevel level, CarriageDims dims) {
            games.brennan.dungeontrain.editor.WorkbenchEditor.stampPlot(level, stagedId);
        }
        @Override public void enter(ServerPlayer player, boolean onTop, boolean stamp, EditorPlotArrival.Inside inside) {
            ServerLevel overworld = player.getServer().overworld();
            if (stamp) games.brennan.dungeontrain.editor.WorkbenchEditor.stampPlot(overworld, stagedId);
            games.brennan.dungeontrain.editor.WorkbenchEditor.enter(player, overworld, stagedId, onTop, inside);
        }
        /** A staged build's walk never restamps: it holds a GUI-staged build the panel must not reload. */
        @Override public void walkTo(ServerPlayer player, boolean onTop) {
            games.brennan.dungeontrain.editor.EditorCategory.bringPlotForward(player, this);   // never an unstamped plot mid-fill
            enter(player, onTop, false, EditorPlotArrival.Inside.FRONT_DOOR);
        }
        @Override public void enterInside(ServerPlayer player, EditorPlotArrival.Inside inside) {
            games.brennan.dungeontrain.editor.EditorCategory.bringPlotForward(player, this);
            enter(player, false, false, inside);
        }

        @Override public Optional<StructureTemplate> bundled(ServerLevel level, CarriageDims dims) {
            return Optional.empty();
        }

        @Override public BlockPos editorPlotOrigin(ServerLevel level, CarriageDims dims) {
            return games.brennan.dungeontrain.editor.WorkbenchEditor.plotOrigin(level, stagedId);
        }

        @Override public Vec3i plotSize(CarriageDims dims) {
            return games.brennan.dungeontrain.editor.WorkbenchEditor.plotSize(stagedId);
        }
    }
}
