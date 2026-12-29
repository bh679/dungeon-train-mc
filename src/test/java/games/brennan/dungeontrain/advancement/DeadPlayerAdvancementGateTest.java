package games.brennan.dungeontrain.advancement;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link DeadPlayerAdvancementGate}: nothing earned on the death screen bar The Great Beyond and capstones. */
final class DeadPlayerAdvancementGateTest {

    private static final ResourceLocation ECHO_ENCOUNTER =
        ResourceLocation.fromNamespaceAndPath("dungeontrain", "dungeon_train/echo_encounter");
    private static final ResourceLocation VANILLA_KILL =
        ResourceLocation.withDefaultNamespace("adventure/kill_a_mob");
    private static final ResourceLocation CAPSTONE =
        ResourceLocation.fromNamespaceAndPath("dungeontrain", "dungeon_train/completionist");

    private static final ResourceLocation SOUND_CHECK =
        ResourceLocation.fromNamespaceAndPath("dungeontrain", "dungeon_train/changed_engine_volume");
    private static final ResourceLocation HUNGRY_FOR_APPLES =
        ResourceLocation.fromNamespaceAndPath("dungeontrain", "dungeon_train/upgraded_backpack");
    private static final ResourceLocation ATE_BACKPACK =
        ResourceLocation.fromNamespaceAndPath("dungeontrain", "dungeon_train/ate_edible_backpack");

    private static final Predicate<ResourceLocation> NONE_DERIVED = id -> false;
    private static final Predicate<ResourceLocation> CAPSTONE_DERIVED = CAPSTONE::equals;

    @Test
    @DisplayName("alive (or in the tick of death): every award passes")
    void aliveAllowsEverything() {
        assertFalse(DeadPlayerAdvancementGate.refuses(false, ECHO_ENCOUNTER, NONE_DERIVED));
        assertFalse(DeadPlayerAdvancementGate.refuses(false, VANILLA_KILL, NONE_DERIVED));
    }

    @Test
    @DisplayName("on the death screen: ordinary advancements of any namespace are refused")
    void deadRefusesOrdinary() {
        assertTrue(DeadPlayerAdvancementGate.refuses(true, ECHO_ENCOUNTER, NONE_DERIVED));
        assertTrue(DeadPlayerAdvancementGate.refuses(true, VANILLA_KILL, NONE_DERIVED));
    }

    @Test
    @DisplayName("after death: lying dead or visiting the tribute room, either one counts")
    void tributeRoomCountsAsAfterDeath() {
        assertTrue(DeadPlayerAdvancementGate.isAfterDeath(true, false));
        assertTrue(DeadPlayerAdvancementGate.isAfterDeath(false, true));
        assertTrue(DeadPlayerAdvancementGate.isAfterDeath(true, true));
        assertFalse(DeadPlayerAdvancementGate.isAfterDeath(false, false));
    }

    @Test
    @DisplayName("on the death screen: The Great Beyond still passes")
    void deadAllowsGreatBeyond() {
        assertFalse(DeadPlayerAdvancementGate.refuses(true, SurveyAdvancement.ID, NONE_DERIVED));
    }

    @Test
    @DisplayName("after death: the emerald advancements still pass")
    void deadAllowsEmeralds() {
        assertFalse(DeadPlayerAdvancementGate.refuses(true, EmeraldAdvancements.FILTHY_RICH, NONE_DERIVED));
        assertFalse(DeadPlayerAdvancementGate.refuses(true, EmeraldAdvancements.MONEY_TO_BURN, NONE_DERIVED));
    }

    @Test
    @DisplayName("on the death screen: advancements granted by other advancements still pass")
    void deadAllowsGrantedByOthers() {
        assertFalse(DeadPlayerAdvancementGate.refuses(true, CAPSTONE, CAPSTONE_DERIVED));
        assertTrue(DeadPlayerAdvancementGate.refuses(true, ECHO_ENCOUNTER, CAPSTONE_DERIVED));
    }

    @Test
    @DisplayName("tribute room: Sound Check is earned there, but not on the death screen or by this rule elsewhere")
    void soundCheckEarnedOnVisitOnly() {
        assertTrue(DeadPlayerAdvancementGate.isEarnedOnVisit(false, true, SOUND_CHECK));
        assertFalse(DeadPlayerAdvancementGate.isEarnedOnVisit(true, true, SOUND_CHECK));
        assertFalse(DeadPlayerAdvancementGate.isEarnedOnVisit(true, false, SOUND_CHECK));
        assertFalse(DeadPlayerAdvancementGate.isEarnedOnVisit(false, false, SOUND_CHECK));
        assertTrue(DeadPlayerAdvancementGate.refuses(true, SOUND_CHECK, NONE_DERIVED));
    }

    @Test
    @DisplayName("tribute room: Hungry for Apples is earned there, but not on the death screen")
    void hungryForApplesEarnedOnVisitOnly() {
        assertTrue(DeadPlayerAdvancementGate.isEarnedOnVisit(false, true, HUNGRY_FOR_APPLES));
        assertFalse(DeadPlayerAdvancementGate.isEarnedOnVisit(true, true, HUNGRY_FOR_APPLES));
        assertFalse(DeadPlayerAdvancementGate.isEarnedOnVisit(true, false, HUNGRY_FOR_APPLES));
        assertTrue(DeadPlayerAdvancementGate.refuses(true, HUNGRY_FOR_APPLES, NONE_DERIVED));
    }

    @Test
    @DisplayName("tribute room: every other advancement stays refused")
    void othersNotEarnedOnVisit() {
        assertFalse(DeadPlayerAdvancementGate.isEarnedOnVisit(false, true, ATE_BACKPACK));
        assertFalse(DeadPlayerAdvancementGate.isEarnedOnVisit(false, true, ECHO_ENCOUNTER));
        assertFalse(DeadPlayerAdvancementGate.isEarnedOnVisit(false, true, VANILLA_KILL));
        assertFalse(DeadPlayerAdvancementGate.isEarnedOnVisit(false, true, null));
    }

    @Test
    @DisplayName("a null id is never refused")
    void nullIdPasses() {
        assertFalse(DeadPlayerAdvancementGate.refuses(true, null, NONE_DERIVED));
    }
}
