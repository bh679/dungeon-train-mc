package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.builder.BuilderMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the picker tile → editor category mapping. The title screen's Train Editor button opens the
 * builder picker, so this is what decides where a click lands; getting it wrong sends an author to
 * the wrong plots with nothing to say it happened.
 */
final class BuilderModeCategoryTest {

    /** Every mode but Review Builds, which enters no category. */
    private static List<BuilderMode> categoryModes() {
        return Arrays.stream(BuilderMode.values()).filter(mode -> mode != BuilderMode.REVIEW).toList();
    }

    @Test
    @DisplayName("Review Builds has a command but no category, so nothing standing is ever switched away from")
    void reviewEntersNoCategory() {
        assertNull(BuilderModeCategory.of(BuilderMode.REVIEW));
        assertEquals(Optional.empty(), BuilderModeCategory.modeOf(null));
        assertEquals("dungeontrain editor review", BuilderModeCategory.openCommand(BuilderMode.REVIEW));
        assertEquals("dungeontrain editor portals", BuilderModeCategory.openCommand(BuilderMode.TRAIN_DIMENSIONS));
    }

    @Test
    @DisplayName("Each tile maps to the category its builder-facing name describes")
    void mapsEachMode() {
        assertEquals(EditorCategory.CARRIAGES, BuilderModeCategory.of(BuilderMode.TRAIN_OUTSIDE));
        assertEquals(EditorCategory.CONTENTS, BuilderModeCategory.of(BuilderMode.INSIDE_CARRIAGE));
        assertEquals(EditorCategory.TRACKS, BuilderModeCategory.of(BuilderMode.TRACKS_TUNNELS));
        assertEquals(EditorCategory.PORTALS, BuilderModeCategory.of(BuilderMode.TRAIN_DIMENSIONS));
    }

    @Test
    @DisplayName("Every mode maps, and no two modes land in the same category")
    void mappingIsTotalAndDistinct() {
        Set<EditorCategory> seen = EnumSet.noneOf(EditorCategory.class);
        for (BuilderMode mode : categoryModes()) {
            EditorCategory category = BuilderModeCategory.of(mode);
            assertNotNull(category, "unmapped mode: " + mode.id());
            assertTrue(seen.add(category), "two modes map to " + category.id());
        }
        assertEquals(categoryModes().size(), seen.size());
    }

    @Test
    @DisplayName("modeOf inverts of: every tile round-trips, and the un-picked category has no tile")
    void modeOfInvertsOf() {
        for (BuilderMode mode : categoryModes()) {
            assertEquals(Optional.of(mode), BuilderModeCategory.modeOf(BuilderModeCategory.of(mode)));
        }
        assertEquals(Optional.empty(), BuilderModeCategory.modeOf(EditorCategory.ARCHITECTURE));
    }

    @Test
    @DisplayName("Every mapped category is a command literal the auto-open can actually send")
    void categoriesRoundTripThroughTheCommandToken() {
        for (BuilderMode mode : categoryModes()) {
            EditorCategory category = BuilderModeCategory.of(mode);
            assertEquals(category, EditorCategory.fromId(category.id()).orElseThrow());
        }
    }
}
