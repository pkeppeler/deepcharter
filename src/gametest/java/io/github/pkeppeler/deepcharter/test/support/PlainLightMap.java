package io.github.pkeppeler.deepcharter.test.support;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.function.Supplier;
import net.minecraft.world.level.chunk.DataLayer;
import org.jspecify.annotations.Nullable;

/** Vanilla's section map for one light engine of a test, copies included: {@code PlainLightMapMixin} leaves it in place. */
public final class PlainLightMap extends Long2ObjectOpenHashMap<DataLayer> {
    private static final long serialVersionUID = 1L;

    /** The thread that is building an engine with the vanilla map, so the server's own light thread keeps ours. */
    private static volatile @Nullable Thread builder;

    /** How often a light engine copied one of these: that the engine really kept it. Written by the test's thread alone. */
    private static int copies;

    @Override
    public PlainLightMap clone() {
        copies++;
        return (PlainLightMap) super.clone();
    }

    public static int copies() {
        return copies;
    }

    /** Builds a light engine that keeps vanilla's map. */
    public static <T> T with(Supplier<T> engine) {
        builder = Thread.currentThread();
        try {
            return engine.get();
        } finally {
            builder = null;
        }
    }

    public static boolean wanted() {
        return builder == Thread.currentThread();
    }
}
