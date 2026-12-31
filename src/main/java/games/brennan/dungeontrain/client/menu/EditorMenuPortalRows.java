package games.brennan.dungeontrain.client.menu;

import games.brennan.dungeontrain.client.menu.number.NumberTitle;

import games.brennan.dungeontrain.net.EditorStatusPacket;
import games.brennan.dungeontrain.portal.PortalRoomCopiesVariant;
import games.brennan.dungeontrain.portal.PortalRoomSettings;

/**
 * The rows that only a portal-room plot shows — its box, what its walls do, and what is
 * found inside it.
 *
 * <p>Extracted from {@link EditorMenuScreen}, which had reached the 800-line ceiling in the
 * coding-style rule before the tab split added to it. These eleven builders are one cohesive
 * group (every one of them is dead unless the player is standing in a portal room) and so
 * are the natural seam. Bodies and signatures are unchanged by the move.</p>
 *
 * <p>Every command here is <b>position-resolved</b> — the server reads which plot the player
 * is standing in rather than taking a model id — so nothing spliced into these strings can go
 * stale.</p>
 */
public final class EditorMenuPortalRows {

    private EditorMenuPortalRows() {}

    /** The command root every row sends to for the room the author is standing in. */
    public static final String STOOD_IN_PREFIX = "dungeontrain editor portals";

    /**
     * The command root for a named room — what the editor screen sends for a room the author is
     * previewing rather than standing in. The server hangs the same settings tree off both roots
     * ({@code EditorCommand.portalRoomSettingNodes}), so a row built with either prefix reaches the
     * same handler.
     */
    public static String prefixFor(String roomName) {
        return STOOD_IN_PREFIX + " room " + roomName;
    }

    /**
     * The row that says what a portal room does at its walls, or null outside a portal room plot.
     *
     * <p>One cycling button rather than a stepper or a drilldown: there are three modes, so any of
     * them is at most two taps away, and staying open lets the player tap past the one they do not
     * want.</p>
     */
    public static CommandMenuEntry wallsModeRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        return new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.modeLabel(currentMode),
            prefix + " mode next");
    }

    /**
     * The Lock row, or null unless the walls seal — the only case where there is a shell for the
     * block to describe.
     *
     * <p>A picker, not a cycle, for the reason {@link #copiesBlockRowFor} is one: the value is any
     * block in the registry, so tapping the row takes whatever the author is holding. An empty hand
     * means no shell at all. No Edit half — a seal of mixed blocks is not what a seal is for.</p>
     */
    public static CommandMenuEntry lockRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        if (!EditorPlotLabelsRenderer.hasLockRowFor(currentMode)) return null;
        return new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.lockLabel(currentMode) + "  " + MenuLang.t("portal.plus_held"),
            prefix + " lock held");
    }

    /**
     * The Copies row, or null unless the walls are set to one of the two endless modes — the only
     * ones that append tiles for the setting to describe.
     */
    public static CommandMenuEntry copiesRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        if (!PortalRoomSettings.parse(currentMode).copiesApply()) return null;
        return new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.copiesLabel(currentMode),
            prefix + " copies next");
    }

    /**
     * One plane's Block row, or null unless Copies is set to Single — the one value that reads a
     * block. The Floor and Roof rows are this same shape, aimed at their own plane.
     *
     * <p>A picker, not a cycle: the value is any block in the registry, so tapping the row takes
     * whatever the author is holding rather than stepping to a "next" nobody could enumerate. The
     * menu is opened by a key toggle rather than by holding a tool, so their main hand is free for
     * the block itself. <b>Edit</b> opens the Block Variant menu on that plane, which is how one
     * block becomes a variant of several.</p>
     */
    public static CommandMenuEntry copiesBlockRowFor(String currentMode, PortalRoomCopiesVariant.Plane plane, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        if (!EditorPlotLabelsRenderer.hasCopiesBlockRowFor(currentMode)) return null;
        // Value on the left, a way into its editor on the right — the same Split the Books row uses.
        return new CommandMenuEntry.Split(
            new CommandMenuEntry.Stay(EditorPlotLabelsRenderer.copiesBlockLabel(plane),
                prefix + " copies " + plane.id() + " held"),
            new CommandMenuEntry.Stay(MenuLang.t("common.edit"),
                prefix + " copies " + plane.id() + " edit"),
            0.72);
    }

    /**
     * The Floor height row — how deep the Single floor is laid — or null when there is no Floor
     * row to sit under.
     *
     * <p>A number row of its own rather than a third cell on the Floor row: that row is already a
     * value and an Edit button. This menu carries no palette to show the current depth, so the
     * pad opens at the floor's minimum. The in-plot panel, which does know the depth, draws the
     * number on the Floor row itself.</p>
     */
    public static CommandMenuEntry copiesFloorHeightRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        if (!EditorPlotLabelsRenderer.hasCopiesBlockRowFor(currentMode)) return null;
        String command = prefix + " copies floor height";
        return CommandMenuEntry.Number.of(MenuLang.t("editor.floor_height"), NumberTitle.of("floor_height"), command,
            games.brennan.dungeontrain.portal.PortalRoomCopiesVariant.MIN_FLOOR_HEIGHT,
            games.brennan.dungeontrain.portal.PortalRoomCopiesVariant.MIN_FLOOR_HEIGHT,
            games.brennan.dungeontrain.portal.PortalRoomCopiesVariant.MAX_FLOOR_HEIGHT, false);
    }

    /**
     * The Ground row, or null unless the walls are Endless Open — the one mode whose copies repeat
     * a floor and nothing else, so the one where it matters which row that floor is.
     */
    public static CommandMenuEntry groundRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        if (!EditorPlotLabelsRenderer.hasGroundRow(currentMode)) return null;
        return new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.groundLabel(currentMode),
            prefix + " ground next");
    }

    /**
     * The Everything Below checkbox, or null unless the ground is raised. Hidden rather than dimmed
     * at the bottom row, which has nothing under it for the box to describe.
     */
    public static CommandMenuEntry groundBelowRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        if (!EditorPlotLabelsRenderer.hasGroundBelowRow(currentMode)) return null;
        return new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.groundBelowLabel(currentMode),
            prefix + " ground below");
    }

    /**
     * The Door Wall row, or null unless the walls are set to Endless Repetition (whose appended tiles
     * carry a wall of their own) or to Void / World Border (Filled or Open corridor mouths).
     *
     * <p>Sits directly under Copies, beside which it belongs: both describe what an appended tile is
     * made of. Off by default, so a room that has never been given the setting shows "Sealed" and
     * behaves exactly as it always did.</p>
     */
    public static CommandMenuEntry doorWallRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        if (!EditorPlotLabelsRenderer.hasDoorWallRow(currentMode)) return null;
        return new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.doorWallLabel(currentMode),
            prefix + " doorwall next");
    }

    /**
     * The Contents row — whether the room is furnished from the ordinary contents pool, and how a
     * furnishing smaller than the room is fitted into it.
     *
     * <p>Shown for every portal room, unlike Copies: furnishing is not a property of the walls, so a
     * sealed room can take one as readily as a repeating one.</p>
     */
    public static CommandMenuEntry roomContentsRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        return new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.roomContentsLabel(currentMode),
            prefix + " contents next");
    }

    /**
     * The Books row — whether every book found in the room is by one author, and how that author is
     * chosen.
     *
     * <p>Shown for every portal room, on the same reasoning as Contents, and deliberately NOT gated
     * on the room being furnished: a room can hold books without drawing a contents template, since
     * its own template may have shelves stamped into it.</p>
     */
    public static CommandMenuEntry roomBooksRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        CommandMenuEntry cycle = new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.roomBooksLabel(currentMode),
            prefix + " books next");
        // Off has no dials, so the row is the value alone. Once the room stocks an author the Edit
        // button rides beside it rather than taking a row of its own — the weights and the author
        // band belong to the value next to them.
        if (!PortalRoomSettings.parse(currentMode).books().weightsApply()) {
            return cycle;
        }
        return new CommandMenuEntry.Split(cycle,
            new CommandMenuEntry.DrillIn(MenuLang.t("common.edit"), new PortalRoomBooksScreen(currentMode, prefix)),
            0.72);
    }

    /**
     * The Sky row — whether the room is lit as though it stood outdoors, and under which sky.
     *
     * <p>Shown for every portal room, on the same reasoning as Contents and Books: the sky a room
     * stands under is a statement about the place it is pretending to be, not about how it seals or
     * what is furnished into it.</p>
     */
    public static CommandMenuEntry roomSkyRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        return new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.roomSkyLabel(currentMode),
            prefix + " sky next");
    }

    /**
     * The Fog row — whether the room hides its boundary behind fog: Auto (the walls mode's own
     * answer), On or Off.
     *
     * <p>Shown for every portal room, directly under Sky: like the sky, the fog is a statement about
     * the place the room is pretending to be, and an author may want it in a sealed room or out of
     * an endless one.</p>
     */
    public static CommandMenuEntry roomFogRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        return new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.roomFogLabel(currentMode),
            prefix + " fog next");
    }

    /** The Gravestones row — whether the room's signs name recently dead players. Endless Repetition only. */
    public static CommandMenuEntry roomGravesRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        if (!games.brennan.dungeontrain.portal.PortalRoomSettings.parse(currentMode).gravesApply()) return null;
        return new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.roomGravesLabel(currentMode),
            prefix + " graves next");
    }

    /** The Multiplayer row: whether the room may be offered to a player from another world. Every room. */
    public static CommandMenuEntry roomMultiplayerRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        return new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.roomMultiplayerLabel(currentMode),
            prefix + " multiplayer next");
    }

    /**
     * The Entrance row — Two-way, or One-way: once through the entrance hallway's portal the way
     * back is closed and the exit is the way out. Shown for every portal room.
     */
    public static CommandMenuEntry entranceRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        return new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.entranceLabel(currentMode),
            prefix + " entrance next");
    }

    /**
     * The Exits row, or null unless the walls repeat — only an endless room has anywhere to put an
     * extra way back to the train.
     *
     * <p>Shown for <b>both</b> endless modes, unlike Copies. What Copies describes is what an
     * appended tile contains, which Endless Open decides for itself; getting lost is not a property
     * of the walls, so an Endless Open room is asked the question too — it just answers Off by
     * default.</p>
     */
    public static CommandMenuEntry exitsRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        if (!PortalRoomSettings.parse(currentMode).exitsApply()) return null;
        return new CommandMenuEntry.Stay(
            EditorPlotLabelsRenderer.exitsLabel(currentMode),
            prefix + " exits next");
    }

    /**
     * The number row for the {@code X} in "every X tiles" / "one tile in X", or null when Exits is not
     * showing or is set to Off.
     *
     * <p>Hidden rather than greyed out at Off, because a spacing for corridors that are not being
     * laid is a control with nothing on the other end of it — the same reason the Copies row is
     * absent rather than dimmed under a mode that makes no copies.</p>
     */
    public static CommandMenuEntry exitEveryRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        PortalRoomSettings settings = PortalRoomSettings.parse(currentMode);
        if (!settings.exitsApply() || !settings.exits().lays()) return null;

        String command = prefix + " exitevery";
        return CommandMenuEntry.Number.of(EditorPlotLabelsRenderer.exitEveryLabel(currentMode),
            NumberTitle.of("exit_every"), command, settings.exits().every(),
            games.brennan.dungeontrain.portal.PortalRoomExits.MIN_EVERY,
            games.brennan.dungeontrain.portal.PortalRoomExits.MAX_EVERY, false);
    }

    /**
     * The Door distance number row — how many blocks of plain stand between an Endless Open room and
     * each corridor — or null under any mode whose walls are not open.
     */
    public static CommandMenuEntry doorDistanceRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        PortalRoomSettings settings = PortalRoomSettings.parse(currentMode);
        if (!settings.doorDistanceApplies()) return null;
        return CommandMenuEntry.Number.of(EditorPlotLabelsRenderer.doorDistanceLabel(currentMode),
            NumberTitle.of("door_distance"), prefix + " doordistance", settings.doorDistance().value(),
            0, games.brennan.dungeontrain.portal.PortalRoomDoorDistance.MAX, false);
    }

    /**
     * The moved-exit number row, or null unless Exits is set to Random.
     *
     * <p>Random alone: walling off the way straight back out is only fair when there is something
     * unpredictable to go and find. Under the lattice a player could work out the walk in advance,
     * and under Off it would wall the only way onward there is.</p>
     */
    public static CommandMenuEntry exitMoveRowFor(String currentMode, String prefix) {
        if (currentMode == null || EditorStatusPacket.NO_MODE.equals(currentMode)) return null;
        PortalRoomSettings settings = PortalRoomSettings.parse(currentMode);
        if (!settings.exitsApply() || !settings.exits().movesApply()) return null;

        String command = prefix + " exitmove";
        return CommandMenuEntry.Number.of(EditorPlotLabelsRenderer.exitMoveLabel(currentMode),
            NumberTitle.of("exit_move"), command, settings.exits().moveChance(),
            games.brennan.dungeontrain.portal.PortalRoomExits.MOVE_NEVER,
            games.brennan.dungeontrain.portal.PortalRoomExits.MOVE_ALWAYS, false);
    }

    /**
     * A number row for one axis of a portal room's box, or null when the server hasn't reported a
     * size (i.e. this isn't a portal room plot).
     *
     * <p>Click nudges up by one and shift- or right-click down, keeping the menu open so the player
     * can tap; cmd-click types an exact value. Values are clamped server-side: width and height cannot
     * go below what the corridor mouth needs to stay sealed, and height cannot reach into the next
     * portal pair's Y lane. Tapping {@code −} past the floor simply stops.</p>
     */
    public static CommandMenuEntry sizeRowFor(String axis, String label, int current, String prefix) {
        if (current == EditorStatusPacket.NO_SIZE) return null;
        String command = prefix + " " + axis;
        // The parser's loosest window; PortalRoomLayout.clampSize holds a typed size inside this
        // world's floors and ceilings, visibly.
        return CommandMenuEntry.Number.of(MenuLang.t("common.value_in_parens", label, current),
            NumberTitle.of(axis), command, current,
            Math.min(games.brennan.dungeontrain.portal.PortalRoomLayout.MIN_LENGTH,
                games.brennan.dungeontrain.portal.PortalRoomLayout.MIN_HEIGHT),
            Math.max(games.brennan.dungeontrain.portal.PortalRoomLayout.MAX_LENGTH,
                Math.max(games.brennan.dungeontrain.portal.PortalRoomLayout.MAX_WIDTH,
                    games.brennan.dungeontrain.portal.PortalRoomLayout.MAX_HEIGHT)), false);
    }

    // ------------------------------------------------------------------
    // Stood-in overloads — the bare root, for the world-space menu and the tests
    // ------------------------------------------------------------------

    /** {@link #wallsModeRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry wallsModeRowFor(String currentMode) {
        return wallsModeRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #lockRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry lockRowFor(String currentMode) {
        return lockRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #copiesRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry copiesRowFor(String currentMode) {
        return copiesRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #groundRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry groundRowFor(String currentMode) {
        return groundRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #groundBelowRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry groundBelowRowFor(String currentMode) {
        return groundBelowRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #doorWallRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry doorWallRowFor(String currentMode) {
        return doorWallRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #roomContentsRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry roomContentsRowFor(String currentMode) {
        return roomContentsRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #roomBooksRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry roomBooksRowFor(String currentMode) {
        return roomBooksRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #roomSkyRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry roomSkyRowFor(String currentMode) {
        return roomSkyRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #roomFogRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry roomFogRowFor(String currentMode) {
        return roomFogRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #entranceRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry entranceRowFor(String currentMode) {
        return entranceRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #exitsRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry exitsRowFor(String currentMode) {
        return exitsRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #exitEveryRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry exitEveryRowFor(String currentMode) {
        return exitEveryRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #exitMoveRowFor(String, String)} for the room the author is standing in. */
    public static CommandMenuEntry exitMoveRowFor(String currentMode) {
        return exitMoveRowFor(currentMode, STOOD_IN_PREFIX);
    }

    /** {@link #copiesBlockRowFor(String, PortalRoomCopiesVariant.Plane, String)} for the stood-in room. */
    public static CommandMenuEntry copiesBlockRowFor(String currentMode, PortalRoomCopiesVariant.Plane plane) {
        return copiesBlockRowFor(currentMode, plane, STOOD_IN_PREFIX);
    }

    /** {@link #sizeRowFor(String, String, int, String)} for the stood-in room. */
    public static CommandMenuEntry sizeRowFor(String axis, String label, int current) {
        return sizeRowFor(axis, label, current, STOOD_IN_PREFIX);
    }
}
