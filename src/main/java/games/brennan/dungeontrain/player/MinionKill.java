package games.brennan.dungeontrain.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * The kill that cost a player their pacifist life without them striking a blow: one made by a mob they
 * summoned (Summon Mob) or converted (Convert Mob). Kept on {@link PlayerRunState} so the advancements
 * screen can still name the mob after a relog.
 *
 * <p>Both names are {@link Component}s, not text: an unnamed mob goes by its type, which each reader
 * sees in their own language.</p>
 *
 * @param summoned true for a summoned minion, false for a converted mob
 * @param mob      the killer's name
 * @param victim   the name of what it killed
 */
public record MinionKill(boolean summoned, Component mob, Component victim) {

    static final String KEY_SUMMONED = "advancements.dungeontrain.lost_to.summoned_mob";
    static final String KEY_CONVERTED = "advancements.dungeontrain.lost_to.converted_mob";

    public static final Codec<MinionKill> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.BOOL.fieldOf("summoned").forGetter(MinionKill::summoned),
        ComponentSerialization.CODEC.fieldOf("mob").forGetter(MinionKill::mob),
        ComponentSerialization.CODEC.fieldOf("victim").forGetter(MinionKill::victim)
    ).apply(instance, MinionKill::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, MinionKill> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.BOOL, MinionKill::summoned,
        ComponentSerialization.STREAM_CODEC, MinionKill::mob,
        ComponentSerialization.STREAM_CODEC, MinionKill::victim,
        MinionKill::new
    );

    /** "Gribble, your converted mob, killed Creeper". */
    public MutableComponent describe() {
        return Component.translatable(summoned ? KEY_SUMMONED : KEY_CONVERTED, mob, victim);
    }
}
