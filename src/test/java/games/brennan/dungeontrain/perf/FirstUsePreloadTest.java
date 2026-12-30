package games.brennan.dungeontrain.perf;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FirstUsePreloadTest {

    private static final String OURS = "games.brennan.dungeontrain.";

    @Test
    void listNamesEachClassOnce() throws IOException {
        List<String> names = FirstUsePreload.names();
        assertFalse(names.isEmpty());
        assertEquals(names.size(), new HashSet<>(names).size(), "duplicate names in " + FirstUsePreload.LIST);
    }

    @Test
    void ourClassesOnTheListExist() throws IOException {
        List<String> missing = FirstUsePreload.names().stream()
            .filter(name -> name.startsWith(OURS))
            .filter(name -> getClass().getResource("/" + name.replace('.', '/') + ".class") == null)
            .toList();
        assertTrue(missing.isEmpty(), "Renamed or deleted: update or drop these lines in "
            + FirstUsePreload.LIST + ": " + missing);
    }

    @Test
    void listHoldsNoClientOrMixinClasses() throws IOException {
        List<String> wrong = FirstUsePreload.names().stream()
            .filter(name -> name.contains(".client.") || name.contains(".mixin.") || name.contains(".mixins.")
                || name.startsWith("com.mojang.blaze3d."))
            .toList();
        assertTrue(wrong.isEmpty(), wrong.toString());
    }

    @Test
    void aBadNameIsSkippedAndTheRestStillLoad() {
        FirstUsePreload.Result result = FirstUsePreload.load(
            List.of("no.such.Thing", OURS + "perf.FirstUsePreload"), getClass().getClassLoader());
        assertEquals(new FirstUsePreload.Result(1, 1), result);
    }

    @Test
    void loadingDoesNotRunStaticInitialisers() {
        FirstUsePreload.load(List.of(getClass().getName() + "$Probe"), getClass().getClassLoader());
        assertFalse(Boolean.getBoolean(Probe.PROPERTY));
    }

    static final class Probe {
        /** A compile-time constant: reading it does not initialise this class. */
        static final String PROPERTY = "dungeontrain.test.firstUsePreloadProbe";

        static {
            System.setProperty(PROPERTY, "true");
        }
    }
}
