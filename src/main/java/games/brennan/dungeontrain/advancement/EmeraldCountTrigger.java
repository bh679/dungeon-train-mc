package games.brennan.dungeontrain.advancement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.advancements.critereon.ContextAwarePredicate;
import net.minecraft.advancements.critereon.EntityPredicate;
import net.minecraft.advancements.critereon.SimpleCriterionTrigger;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * Fires when a count of emeralds reaches a threshold. Registered twice: {@code emeralds_held} counts what is
 * banked in the player's Dungeon Chest, {@code emeralds_burned} what they have burned this life. Both are fed
 * by {@link EmeraldAdvancements}.
 *
 * <p>JSON shape:
 * <pre>{@code
 * { "trigger": "dungeontrain:emeralds_held",
 *   "conditions": { "threshold": 1000000 } }
 * }</pre>
 */
public final class EmeraldCountTrigger extends SimpleCriterionTrigger<EmeraldCountTrigger.Instance> {

    @Override
    public Codec<Instance> codec() {
        return Instance.CODEC;
    }

    public void trigger(ServerPlayer player, long emeralds) {
        trigger(player, instance -> instance.matches(emeralds));
    }

    public record Instance(Optional<ContextAwarePredicate> player, long threshold)
        implements SimpleCriterionTrigger.SimpleInstance {

        public static final Codec<Instance> CODEC = RecordCodecBuilder.create(in -> in.group(
            EntityPredicate.ADVANCEMENT_CODEC.optionalFieldOf("player").forGetter(Instance::player),
            Codec.LONG.fieldOf("threshold").forGetter(Instance::threshold)
        ).apply(in, Instance::new));

        public boolean matches(long emeralds) {
            return emeralds >= threshold;
        }
    }
}
