package io.github.pkeppeler.deepcharter.client.scanner.xray;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMesher.Mesh;
import io.github.pkeppeler.deepcharter.client.theme.XrayLook;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The shape of the explored ground on the graphics card (#2292), kept up with what arrives. The shapes are worked out
 * and laid out on the game's worker threads, a region at a time; the render thread hands over the packed cubes and
 * uploads what comes back. Render thread, but for the work itself.
 */
public final class XrayModel implements AutoCloseable {
    /** Regions being worked out at a time, so the game's own chunks keep their share of the threads. */
    private static final int AT_WORK = 6;

    /** The most bytes one frame uploads, past its first region. */
    private static final int UPLOAD_BYTES = 4 * 1024 * 1024;

    private final Source source;
    private final BlockPos anchor;
    private final XrayLook look;

    /** The shapes of the cubes of each region, and its buffer once it has one. */
    private final Long2ObjectOpenHashMap<Map<Long, Mesh>> meshes = new Long2ObjectOpenHashMap<>();

    private final Long2ObjectOpenHashMap<XrayRegion> regions = new Long2ObjectOpenHashMap<>();

    /** The cubes of each region to work out again, the region that has waited longest first. */
    private final LongLinkedOpenHashSet waiting = new LongLinkedOpenHashSet();

    private final Long2ObjectOpenHashMap<LongOpenHashSet> changed = new Long2ObjectOpenHashMap<>();
    private final XrayHeap heap = new XrayHeap();
    private final List<Job> jobs = new ArrayList<>();
    private int version;
    private Work work = new Work(0, 0, 0, 0, 0);

    /** Where the ground comes from. */
    public interface Source {
        /** The cells of a cube, to be unpacked on another thread, or empty when nothing is known of it. */
        Optional<Supplier<short[]>> cube(long section);

        XrayPalette palette();
    }

    private record Done(Map<Long, Mesh> meshes, XrayRegion.Built built, long nanos) {}

    private record Job(long region, CompletableFuture<Done> done) {}

    /**
     * What has been done since the start.
     *
     * @param cubes the cubes worked out
     * @param workerNanos the time that and the laying out took on the workers
     * @param clientNanos the render thread's time to hand over the cubes and to upload what came back
     * @param uploads the regions uploaded
     * @param uploadedBytes their bytes
     */
    public record Work(int cubes, long workerNanos, long clientNanos, int uploads, long uploadedBytes) {
        private Work plus(int cubes, long workerNanos, long clientNanos, int uploads, long uploadedBytes) {
            return new Work(
                    this.cubes + cubes,
                    this.workerNanos + workerNanos,
                    this.clientNanos + clientNanos,
                    this.uploads + uploads,
                    this.uploadedBytes + uploadedBytes);
        }
    }

    /** The model draws {@code source} with places from {@code anchor}, near which floats are exact. */
    public XrayModel(Source source, BlockPos anchor, XrayLook look) {
        this.source = source;
        this.anchor = anchor;
        this.look = look;
    }

    BlockPos anchor() {
        return anchor;
    }

    XrayLook look() {
        return look;
    }

    /** Differs after each change of what is drawn. */
    int version() {
        return version;
    }

    Long2ObjectOpenHashMap<XrayRegion> regions() {
        return regions;
    }

    public Work work() {
        return work;
    }

    public boolean isWhole() {
        return waiting.isEmpty() && jobs.isEmpty();
    }

    XrayHeap heap() {
        return heap;
    }

    /** The cube {@code section} has arrived or changed: its shape follows, and the sides of those beside it. */
    public void arrived(long section) {
        change(section);
        for (Direction direction : Direction.values()) {
            long beside = SectionPos.offset(section, direction);
            Map<Long, Mesh> region = meshes.get(XrayRegion.of(beside));
            if (region != null && region.containsKey(beside)) {
                change(beside);
            }
        }
    }

    private void change(long section) {
        long region = XrayRegion.of(section);
        changed.computeIfAbsent(region, _ -> new LongOpenHashSet()).add(section);
        waiting.add(region);
    }

    /** Takes in what the workers have done, and gives them the next regions. Once a frame, before the drawing. */
    void update() {
        if (isWhole()) {
            return;
        }
        long start = System.nanoTime();
        int uploaded = 0;
        for (Job job : List.copyOf(jobs)) {
            if (job.done().isDone() && uploaded < UPLOAD_BYTES) {
                jobs.remove(job);
                uploaded += take(job);
            }
        }
        var next = waiting.iterator();
        while (jobs.size() < AT_WORK && next.hasNext()) {
            long region = next.nextLong();
            // One at a time for a region: the second starts from the shapes the first left.
            if (jobs.stream().noneMatch(job -> job.region() == region)) {
                next.remove();
                start(region);
            }
        }
        work = work.plus(0, 0, System.nanoTime() - start, 0, 0);
    }

    private int take(Job job) {
        Done done;
        try {
            done = job.done().join();
        } catch (RuntimeException e) {
            DeepCharter.LOGGER.error("A part of the 3D view is not shown", e);
            return 0;
        }
        meshes.put(job.region(), done.meshes());
        int bytes = done.built().bytes().remaining();
        XrayRegion old = regions.put(job.region(), XrayRegion.upload(done.built(), heap));
        if (old != null) {
            old.close();
        }
        version++;
        work = work.plus(0, done.nanos(), 0, 1, bytes);
        return bytes;
    }

    private void start(long region) {
        LongOpenHashSet cubes = changed.remove(region);
        Map<Long, Supplier<short[]>> ground = new HashMap<>();
        cubes.forEach((long section) -> {
            source.cube(section).ifPresent(cube -> ground.put(section, cube));
            for (Direction direction : Direction.values()) {
                long beside = SectionPos.offset(section, direction);
                source.cube(beside).ifPresent(cube -> ground.put(beside, cube));
            }
        });
        Map<Long, Mesh> before = Optional.ofNullable(meshes.get(region)).orElse(Map.of());
        XrayPalette palette = source.palette();
        work = work.plus(cubes.size(), 0, 0, 0, 0);
        jobs.add(new Job(
                region,
                CompletableFuture.supplyAsync(
                        () -> workOut(cubes, ground, before, palette), Util.backgroundExecutor())));
    }

    /** Runs on a worker thread. */
    private Done workOut(
            Collection<Long> cubes, Map<Long, Supplier<short[]>> ground, Map<Long, Mesh> before, XrayPalette palette) {
        long start = System.nanoTime();
        Map<Long, short[]> unpacked = new HashMap<>();
        ground.forEach((section, cube) -> unpacked.put(section, cube.get()));
        XrayMesher mesher = new XrayMesher();
        Map<Long, Mesh> after = new HashMap<>(before);
        for (long section : cubes) {
            short[] cells = unpacked.get(section);
            if (cells == null) {
                after.remove(section);
                continue;
            }
            short[] @Nullable [] beside = new short[Direction.values().length][];
            for (Direction direction : Direction.values()) {
                beside[direction.get3DDataValue()] = unpacked.get(SectionPos.offset(section, direction));
            }
            after.put(section, mesher.mesh(cells, beside, palette));
        }
        XrayRegion.Built built = XrayRegion.build(after.entrySet(), anchor, palette, look);
        return new Done(after, built, System.nanoTime() - start);
    }

    /** The middle of the region {@code region}, in world blocks. */
    static Vec3 middle(long region) {
        double half = XrayRegion.BLOCKS / 2.0;
        return new Vec3(
                SectionPos.x(region) * XrayRegion.BLOCKS + half,
                SectionPos.y(region) * XrayRegion.BLOCKS + half,
                SectionPos.z(region) * XrayRegion.BLOCKS + half);
    }

    @Override
    public void close() {
        // One still at work frees its bytes when it is done.
        for (Job job : jobs) {
            var _ = job.done().thenAccept(done -> done.built().free());
        }
        jobs.clear();
        waiting.clear();
        changed.clear();
        meshes.clear();
        regions.clear();
        heap.close();
        version++;
    }
}
