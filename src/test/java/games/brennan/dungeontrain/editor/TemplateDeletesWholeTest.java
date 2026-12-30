package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.template.TemplateGate;
import games.brennan.dungeontrain.template.TemplateMeta;
import games.brennan.dungeontrain.train.WholeKind;
import games.brennan.dungeontrain.train.WholeWeights;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Which whole templates lose their weights entry on {@link TemplateDeletes#whole}: a built-in's reset
 * keeps it (its template still ships), a custom's delete takes it. The checkout root is pinned to a
 * temporary folder, so nothing here can write to the shipped {@code weights.json}.
 */
final class TemplateDeletesWholeTest {

    private static final String ID = "whole_delete_test";

    @BeforeEach
    void pinCheckout(@TempDir Path root) {
        SourceTree.setProjectRootForTest(root);
        WholeWeights.clear();
    }

    @AfterEach
    void restore() {
        WholeWeights.clear();
        SourceTree.setProjectRootForTest(null);
    }

    @ParameterizedTest
    @EnumSource(WholeKind.class)
    @DisplayName("Resetting a built-in keeps its weight, stage and name")
    void builtinKeepsItsEntry(WholeKind kind) {
        TemplateMeta shipped = new TemplateMeta(0, TemplateGate.DEFAULT, "stone").withName("Shipped name");
        WholeWeights.injectForTesting(kind, ID, shipped);

        TemplateDeletes.whole(kind, ID, false);

        assertEquals(shipped, WholeWeights.all(kind).get(ID));
        assertEquals(0, WholeWeights.weightFor(kind, ID));
    }

    @ParameterizedTest
    @EnumSource(WholeKind.class)
    @DisplayName("Deleting a custom takes its entry with it")
    void customLosesItsEntry(WholeKind kind) {
        WholeWeights.injectForTesting(kind, ID, new TemplateMeta(7, TemplateGate.DEFAULT, null));

        TemplateDeletes.whole(kind, ID, true);

        assertFalse(WholeWeights.all(kind).containsKey(ID));
    }
}
