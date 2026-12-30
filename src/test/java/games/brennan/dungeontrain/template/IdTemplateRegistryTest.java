package games.brennan.dungeontrain.template;

import games.brennan.dungeontrain.train.WholeCarriage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rules every id-named template registry shares: tier order, shadowing, name checks. */
final class IdTemplateRegistryTest {

    private IdTemplateRegistry<WholeCarriage, Template.WholeCarriage> registry;

    @BeforeEach
    void setUp() {
        registry = new IdTemplateRegistry<>(new IdTemplateRegistry.Spec<>(
            TemplateKind.WHOLE_CARRIAGE, "Test", "test build", "/data/dungeontrain/none/", "none",
            WholeCarriage::isValidName, WholeCarriage::new, Template.WholeCarriage::new));
        registry.load(Set.of("mine", "cave"), Set.of("zoo", "attic", "cave"));
    }

    @Test
    @DisplayName("bundled first, then user, alphabetical in each, a shared id listed once as bundled")
    void orderAndShadowing() {
        assertEquals(List.of("cave", "mine", "attic", "zoo"), registry.ids());
        assertEquals(registry.ids(), registry.items().stream().map(WholeCarriage::id).toList());
        assertEquals(registry.ids(), templateIds(registry.all()));
        assertEquals(List.of("cave", "mine"), templateIds(registry.builtins()));
        assertEquals(List.of("attic", "zoo"), templateIds(registry.customs()));
    }

    @Test
    @DisplayName("lookups ignore case and survive null")
    void lookups() {
        assertEquals(Optional.of(new WholeCarriage("attic")), registry.findItem("ATTIC"));
        assertEquals("cave", registry.find("Cave").orElseThrow().id());
        assertTrue(registry.isBundled("CAVE"));
        assertFalse(registry.isBundled("attic"));
        assertFalse(registry.isBundled(null));
        assertTrue(registry.find(null).isEmpty());
        assertTrue(registry.find("nope").isEmpty());
        assertFalse(registry.unregister(null));
    }

    @Test
    @DisplayName("register adds once and refuses a bad name")
    void register() {
        assertTrue(registry.register("new_one"));
        assertFalse(registry.register("new_one"));
        assertFalse(registry.register("bad name!"));
        assertEquals(List.of("cave", "mine", "attic", "new_one", "zoo"), registry.ids());
    }

    @Test
    @DisplayName("unregister removes user ids only; a shadowed bundled id stays listed")
    void unregister() {
        assertTrue(registry.unregister("ZOO"));
        assertFalse(registry.unregister("mine"));
        assertTrue(registry.unregister("cave"));
        assertEquals(List.of("cave", "mine", "attic"), registry.ids());
    }

    @Test
    @DisplayName("a load replaces what was there and skips invalid names; clear empties both tiers")
    void loadAndClear() {
        registry.load(Set.of("a", "not valid"), Set.of("b", "also-bad"));
        assertEquals(List.of("a", "b"), registry.ids());
        registry.clear();
        assertTrue(registry.ids().isEmpty());
        assertTrue(registry.all().isEmpty());
    }

    @Test
    @DisplayName("returned lists are read-only snapshots")
    void snapshots() {
        List<WholeCarriage> before = registry.items();
        registry.register("later");
        assertEquals(4, before.size());
        assertThrows(UnsupportedOperationException.class, () -> before.add(new WholeCarriage("x")));
        assertThrows(UnsupportedOperationException.class, () -> registry.ids().add("x"));
        assertThrows(UnsupportedOperationException.class, () -> registry.all().clear());
    }

    private static List<String> templateIds(List<Template.WholeCarriage> templates) {
        return templates.stream().map(Template::id).toList();
    }
}
