package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.builder.BuilderMode;

import java.util.Optional;

/**
 * Which editor category each tile on the Train Builder picker stands for.
 *
 * <p>The picker's four tiles are the builder-facing names for four of the technical editor's
 * categories — {@link BuilderMode} has said so in prose since it was written, and the title
 * screen's <b>Train Editor</b> button now opens the same picker, so the mapping has to be
 * something code can read.</p>
 *
 * <p>Its own class rather than a method on {@link BuilderMode}: that enum is deliberately free of
 * editor and client imports so it stays cheap to unit-test, and this mapping is only interesting
 * to the editor.</p>
 */
public final class BuilderModeCategory {

    /** What the Review Builds tile runs. It enters no category, so it has a command of its own. */
    public static final String REVIEW_COMMAND = "dungeontrain editor review";

    private BuilderModeCategory() {}

    /** The command, without its slash, that takes a player to {@code mode} from inside an editor world. */
    public static String openCommand(BuilderMode mode) {
        EditorCategory category = of(mode);
        return category == null ? REVIEW_COMMAND : "dungeontrain editor " + category.id();
    }

    /**
     * The category {@code /dungeontrain editor <id>} should land in for this tile, or null for
     * {@link BuilderMode#REVIEW}, which leaves whatever category is standing where it is.
     */
    public static EditorCategory of(BuilderMode mode) {
        return switch (mode) {
            case WHOLE_CARRIAGES -> EditorCategory.WHOLE;
            case TRAIN_OUTSIDE -> EditorCategory.CARRIAGES;
            case INSIDE_CARRIAGE -> EditorCategory.CONTENTS;
            case TRACKS_TUNNELS -> EditorCategory.TRACKS;
            case TRAIN_DIMENSIONS -> EditorCategory.PORTALS;
            case BUILDINGS -> EditorCategory.BUILDINGS;
            case WORKBENCH -> EditorCategory.WORKBENCH;
            case REVIEW -> null;
        };
    }

    /**
     * The tile that stands for this category, or empty for a category the picker does not show
     * (architecture is stamped alongside the others, never chosen).
     */
    public static Optional<BuilderMode> modeOf(EditorCategory category) {
        if (category == null) return Optional.empty();
        for (BuilderMode mode : BuilderMode.values()) {
            if (of(mode) == category) return Optional.of(mode);
        }
        return Optional.empty();
    }
}
