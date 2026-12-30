package games.brennan.dungeontrain.client.menu.editorscreen;

import games.brennan.dungeontrain.editor.EditorDirtyCheck;

import java.util.ArrayList;
import java.util.List;

/**
 * What Go here asks before it switches the editor to another area.
 *
 * <p>The switch clears every plot, unsaved edits included, so it used to ask "unsaved changes here
 * will be lost" every time. An author who had just saved read that as "your save did not take"
 * (bug report TTT1169M). So it asks only when the server's unsaved list has something on it, and
 * names what: nothing unsaved goes straight through, and a list that has not arrived yet keeps the
 * general warning, because skipping the question on no answer could lose work.</p>
 *
 * <p>Pure over the list, so the decision is testable without a screen.</p>
 */
final class EditorNavConfirm {

    /** How many unsaved templates the question names before it counts the rest. */
    static final int NAMED = 2;

    enum Kind {
        /** Nothing is unsaved: switch without asking. */
        GO,
        /** The server has not answered yet: ask, without claiming anything is unsaved. */
        GENERAL,
        /** Something is unsaved: ask, naming it. */
        NAMED
    }

    /** {@code names} are the templates to name; {@code more} is how many unsaved ones are left out. */
    record Answer(Kind kind, List<String> names, int more) {}

    private EditorNavConfirm() {}

    /** {@code rows} is the last unsaved list the server sent, or null when none has arrived. */
    static Answer decide(List<EditorDirtyCheck.DirtyEntry> rows) {
        if (rows == null) return new Answer(Kind.GENERAL, List.of(), 0);
        List<String> unsaved = new ArrayList<>();
        for (EditorDirtyCheck.DirtyEntry row : rows) {
            // Unpromoted rows are a dev-checkout file mismatch; a switch loses nothing of theirs.
            if (row.isUnsaved()) unsaved.add(row.displayName());
        }
        if (unsaved.isEmpty()) return new Answer(Kind.GO, List.of(), 0);
        int shown = Math.min(NAMED, unsaved.size());
        return new Answer(Kind.NAMED, List.copyOf(unsaved.subList(0, shown)), unsaved.size() - shown);
    }
}
