package games.brennan.dungeontrain.advancement;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link EmeraldAdvancements} and {@link EmeraldCountTrigger}: what counts, and where a million is. */
final class EmeraldAdvancementsTest {

    private static final HolderOwner<DamageType> OWNER = new HolderOwner<>() {};

    private static DamageSource source(ResourceKey<DamageType> type) {
        return new DamageSource(Holder.Reference.createStandAlone(OWNER, type));
    }

    private static EmeraldCountTrigger.Instance shipped(String name, String trigger) throws Exception {
        String path = "/data/dungeontrain/advancement/dungeon_train/" + name + ".json";
        try (InputStream in = EmeraldAdvancementsTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            JsonObject criterion = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                .getAsJsonObject().getAsJsonObject("criteria").getAsJsonObject("milestone");
            assertEquals("dungeontrain:" + trigger, criterion.get("trigger").getAsString());
            return EmeraldCountTrigger.Instance.CODEC
                .parse(JsonOps.INSTANCE, criterion.get("conditions")).getOrThrow();
        }
    }

    @Test
    @DisplayName("both shipped advancements are reached at exactly a million")
    void millionReached() throws Exception {
        for (EmeraldCountTrigger.Instance instance : new EmeraldCountTrigger.Instance[] {
            shipped("filthy_rich", "emeralds_held"), shipped("money_to_burn", "emeralds_burned")}) {
            assertEquals(EmeraldAdvancements.DEFAULT_TARGET, instance.threshold());
            assertFalse(instance.matches(999_999));
            assertTrue(instance.matches(1_000_000));
            assertTrue(instance.matches(Long.MAX_VALUE));
        }
    }

    @Test
    @DisplayName("only fire counts, not lava, explosions or cactus")
    void onlyFire() {
        assertTrue(EmeraldAdvancements.isFire(source(DamageTypes.IN_FIRE)));
        assertTrue(EmeraldAdvancements.isFire(source(DamageTypes.ON_FIRE)));
        assertFalse(EmeraldAdvancements.isFire(source(DamageTypes.LAVA)));
        assertFalse(EmeraldAdvancements.isFire(source(DamageTypes.EXPLOSION)));
        assertFalse(EmeraldAdvancements.isFire(source(DamageTypes.CACTUS)));
        assertFalse(EmeraldAdvancements.isFire(source(DamageTypes.FELL_OUT_OF_WORLD)));
    }

    @Test
    @DisplayName("the burn count adds up and never overflows or goes down")
    void burnCountAdds() {
        assertEquals(576, EmeraldAdvancements.added(0, 576));
        assertEquals(577, EmeraldAdvancements.added(576, 1));
        assertEquals(576, EmeraldAdvancements.added(576, -5));
        assertEquals(Long.MAX_VALUE, EmeraldAdvancements.added(Long.MAX_VALUE - 1, 64));
    }
}
