package games.brennan.dungeontrain.editor;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The editor Settings choices that follow a player from world to world: Editor Menus, the Welcome
 * Panel, and the world's shared rows (Mirror, Frame, Place by Weight and every
 * {@link EditorModeSetting} in both modes).
 *
 * <p>The client keeps them as one line of text in its config and sends that line at login
 * ({@code EditorPrefsPacket}); the server applies it ({@link EditorPrefsService}). Text is
 * {@code key=value} pairs joined by {@code ;}, keys sorted, so the same choices always write the
 * same line. A key that is absent means "no choice yet": nothing is changed for it, which is what
 * keeps an empty config from resetting a world to defaults.</p>
 *
 * <p>Immutable. Reading is lenient, because the line comes off the wire and out of a file a player
 * can edit: unknown keys and unreadable values are dropped.</p>
 */
public record EditorPrefs(Map<String, String> values) {

    /** Editor Menus mode: an {@link EditorMenusMode} id. Per player. */
    public static final String MENUS = "menus";
    /** The visible mode the Menus quick toggle returns to from Off ({@code on} or {@code auto}). Client only. */
    public static final String MENUS_BACK = "menusBack";
    /** Welcome Panel shown ({@code on}) or closed ({@code off}). Per player. */
    public static final String WELCOME = "welcome";
    /** Shared rows outside {@link EditorModeSetting}, keyed like their world-data tags. */
    public static final String MIRROR = "editorMirrorOn";
    public static final String FRAME = "editorFrameOn";
    public static final String WEIGHTED_PLACE = "editorWeightedPlace";

    /** Wire and config cap for the whole line; about three times what every key set at once needs. */
    public static final int MAX_LENGTH = 1024;

    public static final EditorPrefs EMPTY = new EditorPrefs(Map.of());

    private static final String ON = "on";
    private static final String OFF = "off";

    public EditorPrefs {
        values = Collections.unmodifiableMap(new TreeMap<>(values));
    }

    /** The choices in {@code text}; {@link #EMPTY} for null, blank or over-long text. */
    public static EditorPrefs parse(String text) {
        if (text == null || text.isBlank() || text.length() > MAX_LENGTH) return EMPTY;
        Map<String, String> out = new TreeMap<>();
        for (String pair : text.split(";")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String key = pair.substring(0, eq).trim();
            String value = pair.substring(eq + 1).trim().toLowerCase(Locale.ROOT);
            if (isValid(key, value)) out.put(key, value);
        }
        return new EditorPrefs(out);
    }

    /** The config / wire line for these choices. */
    public String format() {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> e : values.entrySet()) {
            if (out.length() > 0) out.append(';');
            out.append(e.getKey()).append('=').append(e.getValue());
        }
        return out.toString();
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    /** The chosen Editor Menus mode, if any. */
    public Optional<EditorMenusMode> menus() {
        return mode(MENUS);
    }

    /** The visible mode Menus returns to from Off, if noted. */
    public Optional<EditorMenusMode> menusBack() {
        return mode(MENUS_BACK);
    }

    /** The on/off choice under {@code key}, if any. */
    public Optional<Boolean> flag(String key) {
        String value = values.get(key);
        return value == null ? Optional.empty() : Optional.of(ON.equals(value));
    }

    public EditorPrefs withMenus(EditorMenusMode mode) {
        return with(MENUS, mode.id());
    }

    public EditorPrefs withMenusBack(EditorMenusMode mode) {
        return mode == EditorMenusMode.OFF ? this : with(MENUS_BACK, mode.id());
    }

    public EditorPrefs withFlag(String key, boolean on) {
        return with(key, on ? ON : OFF);
    }

    /** A copy holding every {@link EditorModeSetting} value of {@code settings}, both modes. */
    public EditorPrefs withModeSettings(EditorModeSettings settings) {
        EditorPrefs out = this;
        for (EditorModeSetting s : EditorModeSetting.values()) {
            for (EditorSettingMode mode : EditorSettingMode.values()) {
                out = out.withFlag(s.tag(mode), settings.get(mode, s));
            }
        }
        return out;
    }

    /** {@code current} with every {@link EditorModeSetting} choice held here laid over it. */
    public EditorModeSettings applyTo(EditorModeSettings current) {
        EditorModeSettings out = current;
        for (EditorModeSetting s : EditorModeSetting.values()) {
            for (EditorSettingMode mode : EditorSettingMode.values()) {
                Optional<Boolean> choice = flag(s.tag(mode));
                if (choice.isPresent()) out = out.with(mode, s, choice.get());
            }
        }
        return out;
    }

    /**
     * Only the per-player choices (Editor Menus, Welcome Panel): what a player who is not the
     * world's host may bring. The shared rows belong to the world they joined.
     */
    public EditorPrefs personalOnly() {
        Map<String, String> out = new TreeMap<>();
        for (String key : new String[] {MENUS, MENUS_BACK, WELCOME}) {
            String value = values.get(key);
            if (value != null) out.put(key, value);
        }
        return new EditorPrefs(out);
    }

    private Optional<EditorMenusMode> mode(String key) {
        String value = values.get(key);
        if (value == null) return Optional.empty();
        for (EditorMenusMode m : EditorMenusMode.values()) {
            if (m.id().equals(value)) return Optional.of(m);
        }
        return Optional.empty();
    }

    private EditorPrefs with(String key, String value) {
        if (value.equals(values.get(key))) return this;
        Map<String, String> out = new TreeMap<>(values);
        out.put(key, value);
        return new EditorPrefs(out);
    }

    private static boolean isValid(String key, String value) {
        if (MENUS.equals(key)) return isModeId(value);
        if (MENUS_BACK.equals(key)) return isModeId(value) && !EditorMenusMode.OFF.id().equals(value);
        if (!isFlagKey(key)) return false;
        return ON.equals(value) || OFF.equals(value);
    }

    private static boolean isModeId(String value) {
        for (EditorMenusMode m : EditorMenusMode.values()) {
            if (m.id().equals(value)) return true;
        }
        return false;
    }

    private static boolean isFlagKey(String key) {
        if (WELCOME.equals(key) || MIRROR.equals(key) || FRAME.equals(key) || WEIGHTED_PLACE.equals(key)) {
            return true;
        }
        for (EditorModeSetting s : EditorModeSetting.values()) {
            for (EditorSettingMode mode : EditorSettingMode.values()) {
                if (s.tag(mode).equals(key)) return true;
            }
        }
        return false;
    }
}
