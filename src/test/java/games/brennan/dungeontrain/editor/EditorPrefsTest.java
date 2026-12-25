package games.brennan.dungeontrain.editor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EditorPrefsTest {

    @Test
    @DisplayName("nothing saved means nothing chosen, so nothing is changed")
    void emptyChangesNothing() {
        for (String text : new String[] {null, "", "   ", ";;;"}) {
            EditorPrefs prefs = EditorPrefs.parse(text);
            assertTrue(prefs.isEmpty());
            assertEquals(Optional.empty(), prefs.menus());
            assertEquals(Optional.empty(), prefs.flag(EditorPrefs.FRAME));
            assertEquals(EditorModeSettings.DEFAULTS, prefs.applyTo(EditorModeSettings.DEFAULTS));
        }
    }

    @Test
    @DisplayName("choices survive being written and read back, and always write the same line")
    void roundTrip() {
        EditorPrefs prefs = EditorPrefs.EMPTY
            .withMenus(EditorMenusMode.OFF)
            .withMenusBack(EditorMenusMode.ON)
            .withFlag(EditorPrefs.WELCOME, false)
            .withFlag(EditorPrefs.FRAME, false)
            .withFlag(EditorPrefs.MIRROR, true);
        String text = prefs.format();
        EditorPrefs back = EditorPrefs.parse(text);
        assertEquals(prefs, back);
        assertEquals(text, back.format());
        assertEquals(Optional.of(EditorMenusMode.OFF), back.menus());
        assertEquals(Optional.of(EditorMenusMode.ON), back.menusBack());
        assertEquals(Optional.of(false), back.flag(EditorPrefs.FRAME));
        assertEquals(Optional.of(true), back.flag(EditorPrefs.MIRROR));
        assertEquals(Optional.empty(), back.flag(EditorPrefs.WEIGHTED_PLACE));
    }

    @Test
    @DisplayName("unknown keys, bad values and over-long text are dropped")
    void lenient() {
        EditorPrefs prefs = EditorPrefs.parse(
            "menus=sideways;bogus=on;editorFrameOn=maybe;=on;noequals;editorRedstoneOn=OFF; welcome = off ;menusBack=off");
        assertEquals("editorRedstoneOn=off;welcome=off", prefs.format());
        assertTrue(EditorPrefs.parse("menus=off;" + "x".repeat(EditorPrefs.MAX_LENGTH)).isEmpty());
    }

    @Test
    @DisplayName("every setting in both modes is carried, and only the chosen ones are laid over a world")
    void modeSettings() {
        EditorModeSettings world = EditorModeSettings.DEFAULTS
            .with(EditorSettingMode.EDITOR, EditorModeSetting.REDSTONE, false)
            .with(EditorSettingMode.TEST, EditorModeSetting.TNT, false);
        EditorPrefs all = EditorPrefs.parse(EditorPrefs.EMPTY.withModeSettings(world).format());
        assertEquals(world, all.applyTo(EditorModeSettings.DEFAULTS));
        assertTrue(all.format().length() < EditorPrefs.MAX_LENGTH / 2);

        EditorPrefs one = EditorPrefs.EMPTY.withFlag(EditorModeSetting.MOBS_LIVE.tag(EditorSettingMode.TEST), true);
        EditorModeSettings laid = one.applyTo(world);
        assertEquals(world.with(EditorSettingMode.TEST, EditorModeSetting.MOBS_LIVE, true), laid);
    }

    @Test
    @DisplayName("a player who is not the host brings only their own choices")
    void personalOnly() {
        EditorPrefs prefs = EditorPrefs.parse("menus=off;welcome=off;editorFrameOn=off;editorTntOn=off");
        assertEquals("menus=off;welcome=off", prefs.personalOnly().format());
    }

    @Test
    @DisplayName("setting a choice to what it already is makes no new copy")
    void unchangedIsSame() {
        EditorPrefs prefs = EditorPrefs.EMPTY.withMenus(EditorMenusMode.ON);
        assertSame(prefs, prefs.withMenus(EditorMenusMode.ON));
        assertSame(prefs, prefs.withMenusBack(EditorMenusMode.OFF));
    }
}
