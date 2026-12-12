package games.brennan.dungeontrain.market;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * A list read one element at a time: what decodes is kept in {@link #good}, and what doesn't (an item
 * from a mod that has since been removed, a record from a newer version) is kept as its raw NBT in
 * {@link #raw} and written back unchanged. With a plain {@code listOf()}, one bad element fails the
 * whole list, and with it every escrow and delivered token a player has.
 */
public record LenientList<T>(List<T> good, List<Tag> raw) {

    public LenientList {
        good = List.copyOf(good);
        raw = raw.stream().map(Tag::copy).toList();
    }

    public static <T> LenientList<T> of(List<T> good) {
        return new LenientList<>(good, List.of());
    }

    /** The codec for a lenient list of {@code element}. */
    public static <T> Codec<LenientList<T>> codec(Codec<T> element) {
        return new Codec<>() {
            @Override
            public <I> DataResult<Pair<LenientList<T>, I>> decode(DynamicOps<I> ops, I input) {
                List<T> good = new ArrayList<>();
                List<Tag> raw = new ArrayList<>();
                DataResult<java.util.function.Consumer<java.util.function.Consumer<I>>> list = ops.getList(input);
                if (list.result().isEmpty()) {
                    // Not a list at all: keep it whole rather than lose it.
                    raw.add(ops.convertTo(NbtOps.INSTANCE, input));
                } else {
                    list.result().get().accept(e -> {
                        var parsed = element.parse(ops, e).result();
                        if (parsed.isPresent()) good.add(parsed.get());
                        else raw.add(ops.convertTo(NbtOps.INSTANCE, e));
                    });
                }
                return DataResult.success(Pair.of(new LenientList<>(good, raw), ops.empty()));
            }

            @Override
            public <I> DataResult<I> encode(LenientList<T> value, DynamicOps<I> ops, I prefix) {
                List<I> out = new ArrayList<>();
                for (T t : value.good()) {
                    var enc = element.encodeStart(ops, t);
                    // An element that no longer encodes is left out rather than failing the rest.
                    enc.result().ifPresent(out::add);
                }
                for (Tag t : value.raw()) out.add(NbtOps.INSTANCE.convertTo(ops, t));
                return ops.mergeToList(prefix, out);
            }

            @Override
            public String toString() {
                return "LenientList[" + element + "]";
            }
        };
    }

    public Stream<T> stream() {
        return good.stream();
    }
}
