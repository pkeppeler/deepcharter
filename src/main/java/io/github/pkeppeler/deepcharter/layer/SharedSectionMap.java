package io.github.pkeppeler.deepcharter.layer;

import it.unimi.dsi.fastutil.longs.Long2ObjectFunction;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongObjectBiConsumer;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import java.util.Arrays;
import java.util.function.BiFunction;
import java.util.function.LongFunction;
import net.minecraft.core.SectionPos;
import org.jspecify.annotations.Nullable;

/**
 * The light engine's map from a section to its light, with a copy that costs a few kilobytes at any size (ADR 0308,
 * #1175). The sections sit in small maps, each holding whole chunk columns. A copy shares every one of them, and the
 * side that writes next copies the one it writes to.
 *
 * <p>Vanilla publishes a copy to other threads after each batch of light updates and never writes to it again, so a
 * small map that two copies share is never written to. Like the map it replaces, one thread writes and copies.
 *
 * <p>It extends vanilla's class only because the field has that type. The methods the light engine does not call throw,
 * since the ones inherited would use an empty table without a word. SharedSectionMapTest fails for one left out.
 * {@code equals} with another map of the same size throws too, on purpose: it would walk the entries.
 */
@SuppressWarnings("serial") // vanilla never writes the map out
public final class SharedSectionMap<V> extends Long2ObjectOpenHashMap<V> {
    /** The small maps are a square of this many chunk columns a side, repeated over the world: a power of two. */
    private static final int SIDE = 32;

    private final @Nullable Long2ObjectOpenHashMap<V>[] parts;
    /** Whether this map alone holds the part, so it may write to it. */
    private final boolean[] owned = new boolean[SIDE * SIDE];

    @SuppressWarnings("unchecked") // an array of a generic type
    public SharedSectionMap() {
        this((Long2ObjectOpenHashMap<V>[]) new Long2ObjectOpenHashMap<?>[SIDE * SIDE]);
    }

    private SharedSectionMap(@Nullable Long2ObjectOpenHashMap<V>[] parts) {
        super(1);
        this.parts = parts;
    }

    /** A map with the entries of a vanilla one. */
    public static <V> SharedSectionMap<V> of(Long2ObjectOpenHashMap<V> map) {
        SharedSectionMap<V> shared = new SharedSectionMap<>();
        for (Long2ObjectMap.Entry<V> entry : map.long2ObjectEntrySet()) {
            shared.put(entry.getLongKey(), entry.getValue());
        }
        return shared;
    }

    private static int part(long section) {
        return (SectionPos.x(section) & (SIDE - 1)) + (SectionPos.z(section) & (SIDE - 1)) * SIDE;
    }

    @Override
    public @Nullable V get(long section) {
        Long2ObjectOpenHashMap<V> part = parts[part(section)];
        return part == null ? null : part.get(section);
    }

    @Override
    public boolean containsKey(long section) {
        Long2ObjectOpenHashMap<V> part = parts[part(section)];
        return part != null && part.containsKey(section);
    }

    @Override
    public @Nullable V put(long section, V value) {
        return write(part(section)).put(section, value);
    }

    @Override
    public @Nullable V remove(long section) {
        int at = part(section);
        if (!containsKey(section)) {
            return null;
        }
        Long2ObjectOpenHashMap<V> part = write(at);
        V removed = part.remove(section);
        if (part.isEmpty()) {
            parts[at] = null;
        }
        return removed;
    }

    /** The part, first made this map's own. */
    private Long2ObjectOpenHashMap<V> write(int at) {
        Long2ObjectOpenHashMap<V> part = parts[at];
        if (part == null) {
            part = new Long2ObjectOpenHashMap<>();
        } else if (owned[at]) {
            return part;
        } else {
            part = part.clone();
        }
        parts[at] = part;
        owned[at] = true;
        return part;
    }

    /** A map with the same entries. Neither side sees what the other writes from here on. */
    @Override
    public SharedSectionMap<V> clone() {
        Arrays.fill(owned, false);
        return new SharedSectionMap<>(parts.clone());
    }

    @Override
    public int size() {
        int size = 0;
        for (Long2ObjectOpenHashMap<V> part : parts) {
            size += part == null ? 0 : part.size();
        }
        return size;
    }

    @Override
    public boolean isEmpty() {
        return size() == 0;
    }

    @Override
    public void clear() {
        throw unused();
    }

    @Override
    public FastEntrySet<V> long2ObjectEntrySet() {
        throw unused();
    }

    @Override
    public LongSet keySet() {
        throw unused();
    }

    @Override
    public ObjectCollection<V> values() {
        throw unused();
    }

    @Override
    public V getOrDefault(long section, V otherwise) {
        throw unused();
    }

    @Override
    public boolean containsValue(Object value) {
        throw unused();
    }

    @Override
    public V putIfAbsent(long section, V value) {
        throw unused();
    }

    @Override
    public boolean remove(long section, Object value) {
        throw unused();
    }

    @Override
    public boolean replace(long section, V old, V value) {
        throw unused();
    }

    @Override
    public V replace(long section, V value) {
        throw unused();
    }

    @Override
    public V computeIfAbsent(long section, LongFunction<? extends V> function) {
        throw unused();
    }

    @Override
    public V computeIfAbsent(long section, Long2ObjectFunction<? extends V> function) {
        throw unused();
    }

    @Override
    public V computeIfPresent(long section, BiFunction<? super Long, ? super V, ? extends V> function) {
        throw unused();
    }

    @Override
    public V compute(long section, BiFunction<? super Long, ? super V, ? extends V> function) {
        throw unused();
    }

    @Override
    public V merge(long section, V value, BiFunction<? super V, ? super V, ? extends V> function) {
        throw unused();
    }

    @Override
    public void forEach(LongObjectBiConsumer<? super V> action) {
        throw unused();
    }

    @Override
    public void defaultReturnValue(V value) {
        throw unused();
    }

    @Override
    public int hashCode() {
        throw unused();
    }

    @Override
    public String toString() {
        return size() + " sections";
    }

    private static UnsupportedOperationException unused() {
        return new UnsupportedOperationException("the light engine reads and writes its sections one at a time");
    }
}
