package io.github.pkeppeler.deepcharter.wreck;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * What a wreck's hold has for a salvage (the bay, the hopper and the rack; not the crew's packs), cut to what the
 * locator's panel shows: the few best kinds, and how many more there are.
 *
 * @param known whether the hold was read; false for a wreck never seen, or one whose hold cannot be read
 * @param best the best kinds: ore by what it sells for in all, then anything else by count
 * @param more the kinds left out of {@code best}
 */
public record WreckHold(boolean known, List<Kind> best, int more) {
    /** How many kinds {@link #best} holds at most. */
    public static final int SHOWN = 2;

    public static final WreckHold UNKNOWN = new WreckHold(false, List.of(), 0);

    public record Kind(Identifier item, int count) {
        static final Codec<Kind> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Identifier.CODEC.fieldOf("item").forGetter(Kind::item),
                        Codec.INT.fieldOf("count").forGetter(Kind::count))
                .apply(instance, Kind::new));
        static final StreamCodec<ByteBuf, Kind> STREAM = StreamCodec.composite(
                Identifier.STREAM_CODEC, Kind::item, ByteBufCodecs.VAR_INT, Kind::count, Kind::new);
    }

    static final Codec<WreckHold> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.BOOL.fieldOf("known").forGetter(WreckHold::known),
                    Kind.CODEC.listOf().fieldOf("best").forGetter(WreckHold::best),
                    Codec.INT.fieldOf("more").forGetter(WreckHold::more))
            .apply(instance, WreckHold::new));

    static final StreamCodec<ByteBuf, WreckHold> STREAM = StreamCodec.composite(
            ByteBufCodecs.BOOL,
            WreckHold::known,
            Kind.STREAM.apply(ByteBufCodecs.list(SHOWN)),
            WreckHold::best,
            ByteBufCodecs.VAR_INT,
            WreckHold::more,
            WreckHold::new);

    public WreckHold {
        // A saved list longer than the panel shows is cut to it.
        best = List.copyOf(best.subList(0, Math.min(best.size(), SHOWN)));
    }

    /** The hold of {@code wreck} as it is now; {@link #UNKNOWN} when part of it cannot be read. */
    static WreckHold of(PodEntity wreck) {
        Optional<PodLining.State> lining = PodLining.readable(wreck);
        if (!wreck.cargo().isReadable() || lining.isEmpty()) {
            return UNKNOWN;
        }
        Stream<ItemStack> bay =
                Stream.iterate(0, i -> i < wreck.cargo().reach(), i -> i + 1).map(wreck.cargo()::stackAt);
        List<ItemStack> stacks = Stream.concat(
                        bay, Stream.concat(lining.get().hopper().stream(), lining.get().rack().stream()))
                .toList();
        Map<Item, Integer> counts = new LinkedHashMap<>();
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) {
                counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }
        List<Map.Entry<Item, Integer>> ranked = new ArrayList<>(counts.entrySet());
        ranked.sort(Comparator.<Map.Entry<Item, Integer>>comparingLong(
                        kind -> (long) price(kind.getKey()) * kind.getValue())
                .thenComparingInt(Map.Entry::getValue)
                .reversed());
        List<Kind> best = ranked.stream()
                .limit(SHOWN)
                .map(kind -> new Kind(BuiltInRegistries.ITEM.getKey(kind.getKey()), kind.getValue()))
                .toList();
        return new WreckHold(true, best, ranked.size() - best.size());
    }

    /** What one of {@code item} sells for when it is an ore, else 0. */
    private static int price(Item item) {
        return OreRegistry.typeOf(new ItemStack(item)).map(OreType::value).orElse(0);
    }
}
