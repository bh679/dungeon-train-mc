package games.brennan.dungeontrain.client.menu.plot;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.PackageListClient;
import games.brennan.dungeontrain.client.menu.CommandMenuState;
import games.brennan.dungeontrain.client.menu.WorldPanelInput;
import games.brennan.dungeontrain.client.menu.CommandRunner;
import games.brennan.dungeontrain.client.menu.MenuClickModifiers;
import games.brennan.dungeontrain.client.menu.number.NumberField;
import games.brennan.dungeontrain.client.menu.number.NumberPad;
import games.brennan.dungeontrain.client.menu.number.NumberStepper;
import games.brennan.dungeontrain.client.menu.number.NumberTitle;
import games.brennan.dungeontrain.template.TemplateGate;
import games.brennan.dungeontrain.client.menu.NewSourcePickerScreen;
import games.brennan.dungeontrain.client.menu.PackageListScreen;
import games.brennan.dungeontrain.client.menu.PackageMenuActions;
import games.brennan.dungeontrain.net.PackageListSyncPacket;
import games.brennan.dungeontrain.client.menu.parts.PartPositionMenu;
import games.brennan.dungeontrain.client.menu.plot.EditorTypeMenuRenderer.CellKind;
import games.brennan.dungeontrain.client.menu.plot.EditorTypeMenuRenderer.Hovered;
import games.brennan.dungeontrain.client.EditorStatusHudOverlay;
import games.brennan.dungeontrain.net.EditorTypeMenusPacket;
import games.brennan.dungeontrain.editor.PlotCategory;
import games.brennan.dungeontrain.worldgen.TrainPhase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.util.List;

/**
 * Mouse wiring for the floating template-type menus. Mirrors
 * {@link EditorPlotPanelInputHandler} — press-arm at attack-cancel time,
 * release dispatches the action, defers when the keyboard menu or part
 * menu owns input.
 *
 * <p>Cell-specific dispatch:
 * <ul>
 *   <li>Name cell click → teleport via
 *       {@link EditorPlotTeleport#commandFor(String, String, String)}.</li>
 *   <li>Weight cell click → weight {@code +1} (or {@code -1} on shift)
 *       via {@link EditorPlotTeleport#weightCommandFor(String, String, String, String)}.</li>
 * </ul></p>
 */
@EventBusSubscriber(
    modid = DungeonTrain.MOD_ID,
    value = Dist.CLIENT
)
public final class EditorTypeMenuInputHandler {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Range offered by the typed-weight pad. Every weight pool behind these cells is 0-100
     * ({@code CarriageWeights}, {@code CarriageContentsWeights}, {@code TrackVariantWeights} and
     * both group pools), and the command tree rejects anything outside it, so the pad offers
     * exactly that window.
     */
    private static final int TYPED_WEIGHT_MIN = 0;
    private static final int TYPED_WEIGHT_MAX = 100;

    private static final WorldPanelInput<Hovered> INPUT = new WorldPanelInput<>(
        EditorTypeMenuRenderer::hovered, hit -> hit.cell() == CellKind.NONE,
        EditorTypeMenuInputHandler::shouldHandle, true, EditorTypeMenuInputHandler::dispatch);

    private EditorTypeMenuInputHandler() {}

    /** The press: cancels the world interaction and arms when the crosshair is on a panel cell. */
    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        INPUT.onInteraction(event);
    }

    /** The release of the armed button fires the hit under the crosshair. */
    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        INPUT.onMouseButton(event);
    }

    /** Belt and braces: a left-click-block that slipped past the press cancel must not start block damage. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        INPUT.onLeftClickBlock(event);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!shouldHandle()) return;
        if (Minecraft.getInstance().screen == null) {
            EditorTypeMenuRaycast.updateHovered();
        }
    }

    private static boolean shouldHandle() {
        if (!EditorStatusHudOverlay.isEditorMenusVisible()) return false;
        if (EditorTypeMenuRenderer.menus().isEmpty()) return false;
        if (CommandMenuState.isOpen()) return false;
        if (PartPositionMenu.claimsPointer()) return false;
        if (games.brennan.dungeontrain.client.menu.creakingheart.CreakingHeartPanel.claimsPointer()) return false;
        return true;
    }

    /** The cells that hold a number — weight and the level bounds, on template and Stage rows alike. */
    private static boolean isNumberCell(CellKind cell) {
        return cell == CellKind.WEIGHT || cell == CellKind.MIN_LEVEL || cell == CellKind.MAX_LEVEL;
    }

    /** The world-space panel is a HUD overlay, so the pad returns to the world with it still up. */
    private static void clickNumber(NumberField field, int button, boolean shift) {
        NumberStepper.click(field, button, shift, MenuClickModifiers.cmdDown(), NumberPad.returningTo(null));
    }

    /** A level bound: {@code max} offers blank for "all" and can't go under the row's min. */
    private static NumberField levelNumber(String sub, int min, int max,
                                           java.util.function.Function<String, String> commandFor) {
        boolean isMax = "maxlevel".equals(sub);
        return isMax
            ? NumberField.ofTokens(NumberTitle.of("max_level"),
                max == TemplateGate.ALL ? NumberField.ALL : max, min, TemplateGate.MAX_LEVEL, true, commandFor)
            : NumberField.ofTokens(NumberTitle.of("min_level"), min, 0, TemplateGate.MAX_LEVEL, false, commandFor);
    }

    private static void dispatch(Hovered hit, boolean shift, int button) {
        // Right-click is a number cell's step-down and nothing else.
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && !isNumberCell(hit.cell())) return;
        List<EditorTypeMenusPacket.Menu> menus = EditorTypeMenuRenderer.menus();
        if (hit.menuIdx() < 0 || hit.menuIdx() >= menus.size()) return;
        EditorTypeMenusPacket.Menu menu = menus.get(hit.menuIdx());

        Minecraft mc = Minecraft.getInstance();
        if (mc.getSoundManager() != null) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
        }

        // ↻ on any menu's top row — turn it (and whatever shares its anchor) to face the player,
        // or with shift snap it back to the grid.
        if (hit.cell() == EditorTypeMenuRenderer.CellKind.FACE) {
            games.brennan.dungeontrain.client.menu.EditorPanelFacingEvents.onButton(
                EditorTypeMenuRenderer.facingKey(menu),
                net.minecraft.world.phys.Vec3.atCenterOf(menu.worldPos()),
                EditorTypeMenuRenderer.gridDefault(menu));
            return;
        }

        // Stages management panel — toolbar (Add / Remove) + inline-editable stage rows.
        if (menu.isStagesMenu()) {
            handleStagesMenu(hit, menu, shift, button);
            return;
        }

        // Category bar click → run "dt editor <id>" (CommandRunner expects
        // bare command text, no leading slash — the chat path adds it).
        if (hit.cell() == EditorTypeMenuRenderer.CellKind.CATEGORY) {
            int slot = hit.slotIdx();
            if (slot < 0 || slot >= menu.categoryBar().size()) return;
            EditorTypeMenusPacket.CategoryButton btn = menu.categoryBar().get(slot);
            String cmd = "dt editor " + btn.id();
            LOGGER.debug("[DungeonTrain] EditorTypeMenu category click: {}", cmd);
            CommandRunner.run(cmd);
            return;
        }

        // Package menu top-row cells — independent of any variant index.
        if (hit.cell() == EditorTypeMenuRenderer.CellKind.PKG_RELOAD) {
            LOGGER.debug("[DungeonTrain] EditorTypeMenu pkg Reload click");
            CommandRunner.run("dungeontrain editor import");
            PackageListClient.scheduleRefreshAfterAction();
            return;
        }
        if (hit.cell() == EditorTypeMenuRenderer.CellKind.PKG_OPEN_FOLDER) {
            LOGGER.debug("[DungeonTrain] EditorTypeMenu pkg Open Packages click");
            PackageMenuActions.openDtpacksFolder();
            return;
        }

        // Per-package row cells — variantIdx is the entry index in PackageListClient.entries().
        EditorTypeMenuRenderer.CellKind c = hit.cell();
        if (c == EditorTypeMenuRenderer.CellKind.PKG_NAME
            || c == EditorTypeMenuRenderer.CellKind.PKG_SAVE
            || c == EditorTypeMenuRenderer.CellKind.PKG_OPEN
            || c == EditorTypeMenuRenderer.CellKind.PKG_ENABLE) {
            java.util.List<PackageListSyncPacket.Entry> entries = PackageListClient.entries();
            int idx = hit.variantIdx();
            if (idx < 0 || idx >= entries.size()) return;
            PackageListSyncPacket.Entry entry = entries.get(idx);
            switch (c) {
                case PKG_NAME -> {
                    String cmd = "dungeontrain package activate " + entry.name();
                    LOGGER.debug("[DungeonTrain] EditorTypeMenu pkg activate: {}", cmd);
                    CommandRunner.run(cmd);
                    PackageListClient.scheduleRefreshAfterAction();
                }
                case PKG_SAVE -> {
                    // Fall through to the X-menu drilled at the package list so
                    // the user types the new name there — no parallel typing
                    // buffer needed. Same idiom dispatchNew uses.
                    LOGGER.debug("[DungeonTrain] EditorTypeMenu pkg Save click — opening PackageListScreen");
                    CommandMenuState.openAt(new PackageListScreen());
                }
                case PKG_OPEN -> {
                    LOGGER.debug("[DungeonTrain] EditorTypeMenu pkg Open: {}", entry.name());
                    PackageMenuActions.openWorkingFolder(entry.name());
                }
                case PKG_ENABLE -> {
                    String cmd = "dungeontrain package "
                        + (entry.enabled() ? "disable " : "enable ")
                        + entry.name();
                    LOGGER.debug("[DungeonTrain] EditorTypeMenu pkg toggle enable: {}", cmd);
                    CommandRunner.run(cmd);
                    PackageListClient.scheduleRefreshAfterAction();
                }
                default -> {}
            }
            return;
        }

        // Type-tab click → teleport to the first variant of that type.
        // Collapsed tabs jump to a different row; clicking the expanded tab
        // repeats the current row's first-variant teleport (harmless, same
        // behaviour as the legacy HEADER click).
        if (hit.cell() == EditorTypeMenuRenderer.CellKind.TYPE_TAB) {
            int slot = hit.slotIdx();
            if (slot < 0 || slot >= menu.typeStrip().size()) return;
            EditorTypeMenusPacket.TypeTab tab = menu.typeStrip().get(slot);
            // The Buildings strip's "+ Category" and "Bands" buttons, and its open category's own tab,
            // open the building-category menus in the world beside the panel.
            MenuScreenOpen buildingMenu = buildingCategoryMenu(menu, tab, slot);
            if (buildingMenu != null) {
                CommandMenuState.openAt(buildingMenu.screen());
                return;
            }
            String cmd = EditorPlotTeleport.commandFor(
                tab.plotCategory(), tab.modelId(), tab.modelName());
            if (cmd == null) return;
            LOGGER.debug("[DungeonTrain] EditorTypeMenu type-tab teleport ({}): {}",
                tab.typeName(), cmd);
            CommandRunner.run(cmd);
            return;
        }

        // Sub-variant cell click → teleport to that sub-variant. Cells
        // live on a specific variant row, so variantIdx picks the parent
        // and slotIdx picks the child inside {@code variant.subVariants()}.
        if (hit.cell() == EditorTypeMenuRenderer.CellKind.SUB_VARIANT) {
            if (hit.variantIdx() < 0 || hit.variantIdx() >= menu.variants().size()) return;
            EditorTypeMenusPacket.Variant parent = menu.variants().get(hit.variantIdx());
            int slot = hit.slotIdx();
            if (slot < 0 || slot >= parent.subVariants().size()) return;
            EditorTypeMenusPacket.Variant child = parent.subVariants().get(slot);
            String cmd = EditorPlotTeleport.commandFor(
                child.plotCategory(), child.modelId(), child.modelName());
            if (cmd == null) return;
            LOGGER.debug("[DungeonTrain] EditorTypeMenu sub-variant teleport ({}): {}",
                child.name(), cmd);
            CommandRunner.run(cmd);
            return;
        }

        // Header click → teleport to the first variant in the menu (the one
        // closest to the menu's row-start anchor, useful as a "go to start
        // of this row" shortcut). Only emitted by companion menus now; nav
        // menus replace this with the expanded TYPE_TAB.
        if (hit.cell() == EditorTypeMenuRenderer.CellKind.HEADER) {
            if (menu.variants().isEmpty()) return;
            EditorTypeMenusPacket.Variant first = menu.variants().get(0);
            String cmd = EditorPlotTeleport.commandFor(
                first.plotCategory(), first.modelId(), first.modelName());
            if (cmd == null) return;
            LOGGER.debug("[DungeonTrain] EditorTypeMenu header teleport (first variant '{}'): {}",
                first.name(), cmd);
            CommandRunner.run(cmd);
            return;
        }

        // "+ New" footer click → open the keyboard menu's source picker /
        // typing prompt for this menu's category. variantIdx is -1 for NEW
        // hits so the variant lookup below would short-circuit; handle here
        // before that branch.
        if (hit.cell() == EditorTypeMenuRenderer.CellKind.NEW) {
            LOGGER.debug("[DungeonTrain] EditorTypeMenu New: category '{}'",
                menu.variants().isEmpty() ? "<empty>" : menu.variants().get(0).category());
            dispatchNew(menu);
            return;
        }

        if (hit.variantIdx() < 0 || hit.variantIdx() >= menu.variants().size()) return;
        EditorTypeMenusPacket.Variant variant = menu.variants().get(hit.variantIdx());

        // A contents pool's header is not a template: its name folds the pool's groups, the rest is read-only.
        if (variant.poolHeader()) {
            if (hit.cell() == EditorTypeMenuRenderer.CellKind.NAME) EditorTypeMenuRenderer.togglePool(variant.pool());
            return;
        }

        switch (hit.cell()) {
            case NAME -> {
                // Shift-click a gateable template's name opens the Stage / Custom picker (the
                // floating-menu entry point for linking a template to a Stage). Plain click teleports.
                // Skipped on Sub-Variants rows — they have a dedicated STAGE cell, and the shortcut
                // would misfire on the weight-only "(default)" self-row (not a gateable member).
                if (shift && !isSubVariants(menu) && EditorPlotTeleport.stageApplyCommandFor(
                        variant.plotCategory(), variant.modelId(), variant.modelName(), "custom") != null) {
                    openStagePicker(menu, variant);
                    return;
                }
                String cmd = EditorPlotTeleport.commandFor(
                    variant.plotCategory(), variant.modelId(), variant.modelName());
                if (cmd == null) return;
                LOGGER.debug("[DungeonTrain] EditorTypeMenu teleport: {}", cmd);
                CommandRunner.run(cmd);
            }
            // Dedicated per-part visibility checkbox cell (its own leading column on PARTS rows) — a
            // plain click toggles that part's editor-grid visibility. Replaces the old shift-click-
            // the-name shortcut; the hit-test only yields PART_VISIBLE for PARTS rows.
            case PART_VISIBLE -> {
                String cmd = "dungeontrain editor part display "
                    + variant.modelId() + " " + variant.modelName() + " toggle";
                LOGGER.debug("[DungeonTrain] EditorTypeMenu part-visible: {}", cmd);
                CommandRunner.run(cmd);
            }
            // The commands take a literal value in the same slot as inc / dec, so stepping and
            // typing differ only in the token spliced in.
            case WEIGHT -> {
                if (variant.weight() == games.brennan.dungeontrain.net.EditorPlotLabelsPacket.NO_WEIGHT) return;
                clickNumber(NumberField.ofTokens(NumberTitle.of("weight"), variant.weight(),
                    TYPED_WEIGHT_MIN, TYPED_WEIGHT_MAX, false, token -> weightCommandFor(menu, variant, token)),
                    button, shift);
            }
            // Stage selector cell → open the Stage / Custom picker (chip when linked, ◆? when Custom).
            case STAGE -> openStagePicker(menu, variant);
            // Tunnel rows' Groups cell → the multi-select tunnel group picker.
            case GROUPS -> CommandMenuState.openAt(new games.brennan.dungeontrain.client.menu.TunnelGroupPickerScreen(
                variant.modelId(), variant.name(), variant.groupIds()));
            // Gate cells: while the row is Stage-linked its cells show the Stage's (read-only) gate,
            // so a click opens the picker (re-pick / Custom) instead of editing — which would
            // silently detach. Custom rows edit the inline gate as before.
            case MIN_LEVEL -> { if (!openPickerIfLinked(menu, variant)) dispatchLevel(menu, variant, "minlevel", shift, button); }
            case MAX_LEVEL -> { if (!openPickerIfLinked(menu, variant)) dispatchLevel(menu, variant, "maxlevel", shift, button); }
            case PHASE -> { if (!openPickerIfLinked(menu, variant)) dispatchPhase(menu, variant, hit.slotIdx(), shift); }
            default -> {}
        }
    }

    /** Open the Stage / Custom picker for {@code variant} when it is Stage-linked; returns whether it did. */
    private static boolean openPickerIfLinked(EditorTypeMenusPacket.Menu menu, EditorTypeMenusPacket.Variant variant) {
        if (!variant.isStageLinked()) return false;
        openStagePicker(menu, variant);
        return true;
    }

    /**
     * Open the {@link games.brennan.dungeontrain.client.menu.StagePickerScreen} for {@code variant}.
     * Sub-Variants companion rows target the contents <em>group member</em> picker (parent = the
     * companion's first/"default" row); all other rows use the top-level (category, model) picker.
     */
    private static void openStagePicker(EditorTypeMenusPacket.Menu menu, EditorTypeMenusPacket.Variant variant) {
        if (isSubVariants(menu)) {
            String parentId = menu.variants().get(0).modelId();
            CommandMenuState.openAt(isPortalRoom(variant)
                ? games.brennan.dungeontrain.client.menu.StagePickerScreen.forTrackGroupMember(
                    games.brennan.dungeontrain.track.variant.TrackKind.PORTAL_ROOM.id(),
                    parentId, variant.modelId(), variant.stageIds())
                : games.brennan.dungeontrain.client.menu.StagePickerScreen.forGroupMember(
                    parentId, variant.modelId(), variant.stageIds()));
            return;
        }
        CommandMenuState.openAt(new games.brennan.dungeontrain.client.menu.StagePickerScreen(
            variant.plotCategory(), variant.modelId(), variant.modelName(), variant.primaryStageId()));
    }

    /**
     * Click routing for the world-space Stages panel:
     * <ul>
     *   <li>{@code + Add} → opens the Stages window (with its create-stage typing row).</li>
     *   <li>{@code – Remove} → toggles remove-mode; a stage-row click then deletes that stage.</li>
     *   <li>A column title → sorts the rows by that column; the same title again flips the direction.</li>
     *   <li>A stage row's {@code ≥ / ≤ / O N V E} cells edit that stage's gate live (inline).</li>
     *   <li>A stage row's name → its edit screen (or deletes it while remove-mode is on).</li>
     * </ul>
     */
    private static void handleStagesMenu(Hovered hit, EditorTypeMenusPacket.Menu menu, boolean shift, int button) {
        switch (hit.cell()) {
            case STAGE_ADD, HEADER -> CommandMenuState.openAt(
                new games.brennan.dungeontrain.client.menu.StagesListScreen());
            case STAGE_REMOVE -> EditorTypeMenuRenderer.toggleStagesRemoveMode();
            // Column title: sort by it, or flip the direction if it is already the sort. View state
            // only — nothing goes to the server.
            case STAGE_SORT -> {
                StagesSort.Column[] columns = StagesSort.Column.values();
                if (hit.slotIdx() >= 0 && hit.slotIdx() < columns.length) StagesSort.click(columns[hit.slotIdx()]);
            }
            case NAME -> {
                String id = stageIdAt(menu, hit);
                if (id == null) return;
                if (EditorTypeMenuRenderer.isStagesRemoveMode()) {
                    CommandRunner.run("dungeontrain editor stage delete " + id);
                    EditorTypeMenuRenderer.clearStagesRemoveMode();
                } else {
                    // Toggle this stage as the focused per-stage carriage preview (re-click deselects).
                    // The gate is edited inline on this same row (≥ / ≤ / phase cells), so the old
                    // StageEditScreen drill-in is redundant — clicking the name now selects.
                    CommandRunner.run("dungeontrain editor stage select " + id);
                }
            }
            case MIN_LEVEL, MAX_LEVEL -> {
                String id = stageIdAt(menu, hit);
                if (id == null) return;
                EditorTypeMenusPacket.Variant row = menu.variants().get(hit.variantIdx());
                String sub = hit.cell() == CellKind.MIN_LEVEL ? "minlevel" : "maxlevel";
                clickNumber(levelNumber(sub, row.minLevel(), row.maxLevel(),
                    token -> EditorPlotTeleport.stageLevelCommandFor(id, sub, token)), button, shift);
            }
            case PHASE -> {
                String id = stageIdAt(menu, hit);
                int slot = hit.slotIdx();
                if (id == null || slot < 0 || slot >= TrainPhase.values().length) return;
                TrainPhase phase = TrainPhase.values()[slot];
                int mask = menu.variants().get(hit.variantIdx()).phaseMask();
                boolean on = (mask & phase.bit()) != 0;
                String action = shift ? "others" : (on ? "off" : "on");
                CommandRunner.run(EditorPlotTeleport.stagePhaseCommandFor(id, phase.token(), action));
            }
            case STAGE_BLOCKS -> {
                // The row's icon strip just SELECTS the stage (which auto-opens/closes its panel) —
                // it is no longer an independent panel open/close. Same select-toggle as the name
                // cell. Inert while remove-mode is armed so a mis-click can't act mid-delete.
                if (EditorTypeMenuRenderer.isStagesRemoveMode()) return;
                String id = stageIdAt(menu, hit);
                if (id != null) CommandRunner.run("dungeontrain editor stage select " + id);
            }
            default -> { }
        }
    }

    /** The stage id of the row {@code hit} points at, or null when out of range. */
    private static String stageIdAt(EditorTypeMenusPacket.Menu menu, Hovered hit) {
        if (hit.variantIdx() < 0 || hit.variantIdx() >= menu.variants().size()) return null;
        return menu.variants().get(hit.variantIdx()).modelId();
    }

    /**
     * Bump a per-template gate level bound. On Sub-Variants rows this targets the group member's
     * gate (in the parent's {@code .group.json}); elsewhere the top-level template gate.
     */
    private static void dispatchLevel(EditorTypeMenusPacket.Menu menu, EditorTypeMenusPacket.Variant variant,
                                      String sub, boolean shift, int button) {
        java.util.function.Function<String, String> commandFor;
        if (isSubVariants(menu)) {
            String parentId = menu.variants().get(0).modelId();
            // Portal rooms carry the same panel one template layer up — same parent/member shape,
            // different command prefix (as in the WEIGHT case above).
            commandFor = isPortalRoom(variant)
                ? token -> EditorPlotTeleport.portalRoomGroupLevelCommandFor(parentId, variant.modelId(), sub, token)
                : token -> EditorPlotTeleport.groupMemberLevelCommandFor(parentId, variant.modelId(), sub, token);
        } else {
            commandFor = token -> EditorPlotTeleport.levelCommandFor(
                variant.plotCategory(), variant.modelId(), variant.modelName(), sub, token);
        }
        clickNumber(levelNumber(sub, variant.minLevel(), variant.maxLevel(), commandFor), button, shift);
    }

    /**
     * Toggle the dimension identified by {@code slot} (TrainPhase ordinal) on the variant's gate.
     * Plain click flips that one ({@code on}/{@code off}); shift-click sends the shared {@code others}
     * action — "toggle all but that one" — so this matches the parts menu and the keyboard Phases menu.
     */
    private static void dispatchPhase(EditorTypeMenusPacket.Menu menu, EditorTypeMenusPacket.Variant variant,
                                      int slot, boolean shift) {
        if (slot < 0 || slot >= TrainPhase.values().length) return;
        TrainPhase phase = TrainPhase.values()[slot];
        boolean on = (variant.phaseMask() & phase.bit()) != 0;
        String action = shift ? "others" : (on ? "off" : "on");
        if (isSubVariants(menu)) {
            String parentId = menu.variants().get(0).modelId();
            String cmd = isPortalRoom(variant)
                ? EditorPlotTeleport.portalRoomGroupPhaseCommandFor(
                    parentId, variant.modelId(), phase.token(), action)
                : EditorPlotTeleport.groupMemberPhaseCommandFor(
                    parentId, variant.modelId(), phase.token(), action);
            LOGGER.debug("[DungeonTrain] EditorTypeMenu group phase {} {}: {}", phase.token(), action, cmd);
            CommandRunner.run(cmd);
            return;
        }
        String cmd = EditorPlotTeleport.phaseCommandFor(
            variant.plotCategory(), variant.modelId(), variant.modelName(),
            phase.token(), action);
        if (cmd == null) return;
        LOGGER.debug("[DungeonTrain] EditorTypeMenu phase {} {}: {}", phase.token(), action, cmd);
        CommandRunner.run(cmd);
    }

    /** {@code value} unless it is null or blank, in which case {@code fallback}. */
    /**
     * The HUD's active model id when the player stands in a plot of {@code category}, else empty —
     * so a picker never offers a plot of another kind as "Current".
     */
    private static String standingKindId(PlotCategory category) {
        boolean same = PlotCategory.fromId(EditorStatusHudOverlay.category())
            .map(c -> c == category).orElse(false);
        String id = EditorStatusHudOverlay.modelId();
        return same && id != null ? id : "";
    }

    private static String nonEmptyOr(String value, String fallback) {
        return (value != null && !value.isEmpty()) ? value : fallback;
    }

    private static boolean isSubVariants(EditorTypeMenusPacket.Menu menu) {
        return games.brennan.dungeontrain.editor.VariantOverlayRenderer.SUB_VARIANTS_TYPE_NAME
            .equals(menu.typeName());
    }

    /**
     * True when a Sub-Variants row belongs to a portal room rather than a contents variant. The two
     * share the panel and its cells but not their command prefixes, so every group-edit dispatch has
     * to pick one. Category is the discriminator the server already sets on the row.
     */
    /**
     * The weight command for one row, with {@code token} in the slot that takes {@code inc},
     * {@code dec} or an outright number — the command tree accepts all three there, so stepping
     * and typing differ only in what is spliced in.
     *
     * <p>Sub-variants companion menu: weight cells reference per-member weights (and the parent's
     * editable selfWeight on row 0) inside the parent's .group.json sidecar — route to the
     * group-member weight command, not the top-level contents weight pool (which the spawn
     * pipeline ignores for members). The same command path handles the (default) row by passing
     * parent == child; the server interprets that as a selfWeight edit. Portal rooms carry the
     * same panel one template layer up — same parent/member shape, different command prefix.</p>
     */
    private static String weightCommandFor(EditorTypeMenusPacket.Menu menu,
                                           EditorTypeMenusPacket.Variant variant, String token) {
        if (games.brennan.dungeontrain.editor.VariantOverlayRenderer.SUB_VARIANTS_TYPE_NAME
                .equals(menu.typeName())) {
            if (menu.variants().isEmpty()) return null;
            String parentId = menu.variants().get(0).modelId();
            String memberId = variant.modelId();
            return isPortalRoom(variant)
                ? EditorPlotTeleport.portalRoomGroupWeightCommandFor(parentId, memberId, token)
                : EditorPlotTeleport.groupMemberWeightCommandFor(parentId, memberId, token);
        }
        return EditorPlotTeleport.weightCommandFor(
            variant.plotCategory(), variant.modelId(), variant.modelName(), token);
    }

    private static boolean isPortalRoom(EditorTypeMenusPacket.Variant variant) {
        return variant.plotCategory() == PlotCategory.PORTALS;
    }

    /**
     * Open the keyboard worldspace menu directly at the matching "new
     * variant" picker for this menu's category. Uses
     * {@link CommandMenuState#openAt} so the picker is the only screen on
     * the navigation stack — clicking Back inside the picker closes the
     * menu rather than falling through to MainMenu / EditorMenu, keeping
     * the flow self-contained from the floating panel's perspective.
     *
     * <p>Categories are read from {@code variants.get(0).category()} since
     * every variant in a single floating menu shares its category.</p>
     */
    private static void dispatchNew(EditorTypeMenusPacket.Menu menu) {
        String sizeKey = NewSourcePickerScreen.contentsSizeKey(menu.typeName());
        if (menu.variants().isEmpty()) {
            // A contents size with no templates yet still needs a way to make its first one.
            if (sizeKey != null && games.brennan.dungeontrain.editor.EditorCategory.CONTENTS.id()
                    .equals(menu.activeCategoryId())) {
                CommandMenuState.openAt(new NewSourcePickerScreen(
                    NewSourcePickerScreen.Category.CONTENTS, sizeKey, ""));
            }
            return;
        }
        EditorTypeMenusPacket.Variant first = menu.variants().get(0);
        String category = first.category();
        PlotCategory plotCategory = first.plotCategory();
        // Prefer the player's currently active model id (the one tinted green
        // in the floating menu) so "Current (<id>)" in the picker clones from
        // the variant the player is standing in. Fall back to the first row.
        String activeId = EditorStatusHudOverlay.modelId();
        String currentId = (activeId != null && !activeId.isEmpty())
            ? activeId
            : first.modelId();

        // Sub-variants companion has a special typeName marker; route + New to
        // the CONTENTS_SUB_VARIANT picker with the parent id (= first row's
        // modelId, the "default" sub-variant) as currentId.
        //
        // The parent and the clone source are deliberately separate: the command must target the
        // group's root, because a sub-variant cannot itself be a parent, but "Current" should copy
        // the plot the author is actually standing in — which is a sibling sub-variant whenever they
        // opened this from inside one.
        if (games.brennan.dungeontrain.editor.VariantOverlayRenderer.SUB_VARIANTS_TYPE_NAME
                .equals(menu.typeName())) {
            boolean portals = plotCategory == PlotCategory.PORTALS;
            // A portal room's own name rides in modelName: for every track-side kind modelId is the
            // KIND tag and stays constant across that kind's variants, so it can't name the plot the
            // author is standing in. Contents put their id in modelId, so currentId is already right.
            String sourceId = portals
                ? nonEmptyOr(EditorStatusHudOverlay.modelName(), first.modelId())
                : currentId;
            LOGGER.debug("[DungeonTrain] EditorTypeMenu New: sub-variant of parent '{}' (source '{}')",
                first.modelId(), sourceId);
            NewSourcePickerScreen.Category subCategory = portals
                ? NewSourcePickerScreen.Category.PORTAL_ROOM_SUB_VARIANT
                : NewSourcePickerScreen.Category.CONTENTS_SUB_VARIANT;
            CommandMenuState.openAt(new NewSourcePickerScreen(
                subCategory, null, first.modelId(), sourceId));
            return;
        }

        NewSourcePickerScreen picker = plotCategory == null ? null : switch (plotCategory) {
            case CARRIAGES -> new NewSourcePickerScreen(
                NewSourcePickerScreen.Category.CARRIAGES, null, currentId);
            // The menu is one contents size (Room / Half / Full): offer that size only.
            case CONTENTS -> new NewSourcePickerScreen(
                NewSourcePickerScreen.Category.CONTENTS, sizeKey, currentId);
            // For PARTS the modelId is the kind tag (floor / walls / roof /
            // doors); the picker's "Current" option needs a part variant id,
            // which the variant rows don't represent for the floating-menu
            // entry, so leave currentId blank.
            case PARTS -> new NewSourcePickerScreen(
                NewSourcePickerScreen.Category.PARTS, first.modelId(), "");
            // Chunk parts: modelId is the kind id; "Current" copies the chunk part plot the player
            // stands in, when it is one of this kind.
            case CHUNK_FRAMES -> new NewSourcePickerScreen(
                NewSourcePickerScreen.Category.CHUNK_FRAMES, first.modelId(),
                first.modelId().equals(EditorStatusHudOverlay.modelId()) ? EditorStatusHudOverlay.modelName() : "");
            // Tracks have no source choice today — picker collapses to a
            // single name TypeArg row. Kind tag is the variant's modelId
            // (the server's track-new parser expects the prefixed forms,
            // see EditorPlotTeleport).
            case TRACKS -> new NewSourcePickerScreen(
                NewSourcePickerScreen.Category.TRACKS, first.modelId(), "");
            // Portals: same single-name shape as tracks, dispatched through the portals prefix.
            // Kind tag is the variant's modelId (portal_room).
            case PORTALS -> new NewSourcePickerScreen(
                NewSourcePickerScreen.Category.PORTALS, first.modelId(), "");
            // Whole rooms / groups: Blank / Current. "Current" only when standing in a plot of the
            // same kind — a room id is no source for a group.
            case WHOLE, WHOLE_GROUP, WHOLE_HALF -> new NewSourcePickerScreen(
                plotCategory == PlotCategory.WHOLE_GROUP ? NewSourcePickerScreen.Category.WHOLE_GROUP
                    : plotCategory == PlotCategory.WHOLE_HALF ? NewSourcePickerScreen.Category.WHOLE_HALF
                    : NewSourcePickerScreen.Category.WHOLE,
                null, standingKindId(plotCategory));
            // A new building is a bare pad or a copy of the one stood in (shipped or new).
            case BUILDINGS -> new NewSourcePickerScreen(
                NewSourcePickerScreen.Category.BUILDINGS, first.modelId(),
                first.modelId().equals(EditorStatusHudOverlay.modelId()) ? EditorStatusHudOverlay.modelName() : "");
            // Official buildings are never a source; no models to seed from in architecture.
            // The Workbench is filled from the relay, never by New.
            case LOST_CITY, ARCHITECTURE, WORKBENCH -> null;
        };
        if (picker == null) {
            LOGGER.warn("[DungeonTrain] EditorTypeMenu New: unsupported category '{}'", category);
            return;
        }
        CommandMenuState.openAt(picker);
    }

    private record MenuScreenOpen(games.brennan.dungeontrain.client.menu.MenuScreen screen) {}

    /**
     * The building-category menu a Buildings type-strip click opens, or null for a plain tab: "+ Category"
     * names a new one, "Bands" sets each band's density, and the open category's own tab its settings.
     */
    private static MenuScreenOpen buildingCategoryMenu(EditorTypeMenusPacket.Menu menu,
                                                       EditorTypeMenusPacket.TypeTab tab, int slot) {
        String id = tab.category();
        if (games.brennan.dungeontrain.editor.EditorTypeMenus.BUILDING_CATEGORY_NEW_TAB.equals(id)) {
            return new MenuScreenOpen(games.brennan.dungeontrain.client.menu.editorscreen.BuildingCategoryMenus.newCategoryScreen());
        }
        if (games.brennan.dungeontrain.editor.EditorTypeMenus.BUILDING_BANDS_TAB.equals(id)) {
            return new MenuScreenOpen(games.brennan.dungeontrain.client.menu.editorscreen.BuildingCategoryMenus.bandsScreen());
        }
        if (slot != EditorTypeMenuRenderer.expandedTabIdx(menu)) return null;
        boolean buildingsStrip = menu.typeStrip().stream().anyMatch(t ->
            games.brennan.dungeontrain.editor.EditorTypeMenus.BUILDING_BANDS_TAB.equals(t.category()));
        if (!buildingsStrip) return null;
        var category = games.brennan.dungeontrain.client.menu.editorscreen.BuildingCategoryMenus.forTypeName(tab.typeName());
        return category == null ? null : new MenuScreenOpen(
            games.brennan.dungeontrain.client.menu.editorscreen.BuildingCategoryMenus.categoryScreen(category.id()));
    }
}
