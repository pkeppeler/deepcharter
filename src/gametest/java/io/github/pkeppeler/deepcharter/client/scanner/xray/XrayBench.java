package io.github.pkeppeler.deepcharter.client.scanner.xray;

import io.github.pkeppeler.deepcharter.scanner.explored.ExploredSection;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;

/** A few cubes of made-up ground for the 3D view (#2292), whose work can be held up or made to fail. */
public final class XrayBench {
    private final Map<Long, Supplier<short[]>> cubes = new ConcurrentHashMap<>();
    private final CountDownLatch held = new CountDownLatch(1);

    /** The cube {@code x} cubes east of the first. */
    public static long at(int x) {
        return SectionPos.asLong(x, 0, 0);
    }

    /** Puts rock at the cube {@code section}, with a tunnel through it along x. */
    public XrayBench tunnel(long section) {
        return put(section, new BlockPos(0, 8, 8), new BlockPos(15, 8, 8), XrayMine.VISITED);
    }

    /** Puts rock at the cube {@code section}, with ore in the middle of its east side. */
    public XrayBench ore(long section) {
        return put(section, new BlockPos(14, 8, 8), new BlockPos(14, 8, 8), XrayMine.FIRST_ORE);
    }

    private XrayBench put(long section, BlockPos from, BlockPos to, short number) {
        short[] cells = new short[ExploredSection.BLOCKS];
        Arrays.fill(cells, XrayMine.ROCK);
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            cells[ExploredSection.index(pos.getX(), pos.getY(), pos.getZ())] = number;
        }
        cubes.put(section, () -> cells);
        return this;
    }

    public void remove(long section) {
        cubes.remove(section);
    }

    /** Has the worker that takes the cube {@code section} wait for {@link #release}. */
    public XrayBench hold(long section) {
        Supplier<short[]> cube = Objects.requireNonNull(cubes.get(section), "put here before");
        cubes.put(section, () -> {
            try {
                held.await();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return cube.get();
        });
        return this;
    }

    public void release() {
        held.countDown();
    }

    /** Has the worker that takes the cube {@code section} fail. */
    public XrayBench fail(long section) {
        cubes.put(section, () -> {
            throw new IllegalStateException("made to fail by the test");
        });
        return this;
    }

    /** The view of all that has been put here so far. */
    public XrayMineScreen screen() {
        return new XrayMineScreen(
                section -> Optional.ofNullable(cubes.get(section)), new LongArrayList(cubes.keySet()));
    }

    /** The walls of tunnels, lava and caves that {@code screen} holds. */
    public static int walls(XrayMineScreen screen) {
        return screen.quads(XrayRegion.Layer.NEAR_SOLID);
    }

    /** The marks of ore near open space, and of the rest. */
    public static int[] ores(XrayMineScreen screen) {
        return new int[] {screen.quads(XrayRegion.Layer.NEAR_ORE), screen.quads(XrayRegion.Layer.NEAR_DEEP_ORE)};
    }
}
