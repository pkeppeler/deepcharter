package io.github.pkeppeler.deepcharter.client.scanner.xray;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMesher.Mesh;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMesher.Point;
import io.github.pkeppeler.deepcharter.client.theme.XrayLook;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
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

    /** The marks of the finds in each cube that has any, which are few. */
    private final Long2ObjectOpenHashMap<IntList> finds = new Long2ObjectOpenHashMap<>();

    private final Long2ObjectOpenHashMap<LongOpenHashSet> changed = new Long2ObjectOpenHashMap<>();
    private final XrayHeap heap = new XrayHeap();
    private final List<Job> jobs = new ArrayList<>();
    private int version;
    private boolean refused;
    private Work work = new Work(0, 0, 0, 0, 0);

    /** Where the ground comes from. */
    public interface Source {
        /** The cells of a cube, to be unpacked on another thread, or empty when nothing is known of it. */
        Optional<Supplier<short[]>> cube(long section);

        XrayPalette palette();
    }

    private record Done(Map<Long, Mesh> meshes, XrayRegion.Built built, long nanos) {}

    /** A region at work: its cubes that are worked out again, and the open space beside it that it knows of. */
    private record Job(
            long region, LongOpenHashSet cubes, Long2LongOpenHashMap spaceBeside, CompletableFuture<Done> done) {}

    /**
     * What has been done since the start.
     *
     * @param cubes the cubes worked out
     * @param workerNanos the time that and the laying out took on the workers
     * @param clientNanos the render thread's time to put the first cubes in order, to hand them over and to upload what
     *     came back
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

    public BlockPos anchor() {
        return anchor;
    }

    public XrayLook look() {
        return look;
    }

    /** Differs after each change of what is drawn. */
    public int version() {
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

    /** Begins with the cubes {@code sections}, the regions nearest {@code middle} first, as they show as they are done. */
    public void begin(LongCollection sections, Vec3 middle) {
        long start = System.nanoTime();
        sections.forEach((long section) -> changed.computeIfAbsent(XrayRegion.of(section), _ -> new LongOpenHashSet())
                .add(section));
        changed.keySet()
                .longStream()
                .boxed()
                .sorted(Comparator.comparingDouble(region -> middle(region).distanceToSqr(middle)))
                .forEach(region -> waiting.add(region.longValue()));
        work = work.plus(0, 0, System.nanoTime() - start, 0, 0);
    }

    /** The cube {@code section} has arrived or changed: its shape follows, and the sides of those beside it. */
    public void arrived(long section) {
        if (refused) {
            return;
        }
        change(section);
        for (Direction direction : Direction.values()) {
            long beside = SectionPos.offset(section, direction);
            Map<Long, Mesh> region = meshes.get(XrayRegion.of(beside));
            // One at work for the first time was handed its ground without this cube.
            if ((region != null && region.containsKey(beside))
                    || jobs.stream().anyMatch(job -> job.cubes().contains(beside))) {
                change(beside);
            }
        }
    }

    private void change(long section) {
        long region = XrayRegion.of(section);
        changed.computeIfAbsent(region, _ -> new LongOpenHashSet()).add(section);
        waiting.add(region);
    }

    /** Whether open space lies near {@code pos}, as {@link XrayOre#NEAR} has it. */
    public boolean isNearSpace(BlockPos pos) {
        XraySpace round = new XraySpace(
                SectionPos.asLong(pos),
                section -> space(
                        Optional.ofNullable(meshes.get(XrayRegion.of(section))).orElse(Map.of()), section));
        return round.isNear(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
    }

    /** Whether the graphics card or its driver would not draw the view: it is not tried again. */
    public boolean isRefused() {
        return refused;
    }

    void refuse(RuntimeException why) {
        DeepCharter.LOGGER.error("The 3D view of the mine cannot be drawn here; the flat views go on", why);
        refused = true;
        close();
    }

    /** The block in the middle of the mark of each find drawn. */
    public void eachFind(Consumer<BlockPos> each) {
        finds.long2ObjectEntrySet().fastForEach(cube -> {
            BlockPos corner = SectionPos.of(cube.getLongKey()).origin();
            cube.getValue()
                    .forEach((int mark) -> each.accept(corner.offset(Point.x(mark), Point.y(mark), Point.z(mark))));
        });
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
        // One that failed throws here, which refuses the view: a hole would read as ground not explored.
        Done done = job.done().join();
        int bytes = done.built().bytes().remaining();
        Optional<XrayRegion> now = XrayRegion.upload(done.built(), heap);
        XrayRegion old = now.isPresent() ? regions.put(job.region(), now.get()) : regions.remove(job.region());
        if (old != null) {
            old.close();
        }
        Map<Long, Mesh> before =
                Optional.ofNullable(meshes.put(job.region(), done.meshes())).orElse(Map.of());
        job.cubes().forEach((long cube) -> {
            if (space(before, cube) != space(done.meshes(), cube)) {
                layOutBeside(job.region(), cube);
            }
            Mesh mesh = done.meshes().get(cube);
            if (mesh == null || mesh.finds().isEmpty()) {
                finds.remove(cube);
            } else {
                finds.put(cube, mesh.finds());
            }
        });
        if (done.meshes().values().stream().anyMatch(mesh -> !mesh.ore().isEmpty())
                && !job.spaceBeside().equals(spaceBeside(job.region()))) {
            // A region beside it was done meanwhile, and did not find its ore here yet to have it laid out again.
            waiting.add(job.region());
        }
        version++;
        work = work.plus(0, done.nanos(), 0, now.isPresent() ? 1 : 0, bytes);
        return bytes;
    }

    /** The {@link XraySpace} bits of the cube {@code section} among {@code cubes}. */
    private static long space(Map<Long, Mesh> cubes, long section) {
        Mesh mesh = cubes.get(section);
        return mesh == null ? 0 : mesh.space();
    }

    /** The open space of {@code section} has changed: the regions beside it with ore near it are laid out again. */
    private void layOutBeside(long region, long section) {
        around(section, beside -> {
            long other = XrayRegion.of(beside);
            Map<Long, Mesh> cubes = meshes.get(other);
            Mesh mesh = other == region || cubes == null ? null : cubes.get(beside);
            if (mesh != null && !mesh.ore().isEmpty()) {
                waiting.add(other);
            }
        });
    }

    /** Hands {@code each} the cubes that touch {@code section}, at a corner too. */
    private static void around(long section, LongConsumer each) {
        for (int i = 0; i < 27; i++) {
            if (i != 13) {
                each.accept(SectionPos.offset(section, i % 3 - 1, i / 9 - 1, i / 3 % 3 - 1));
            }
        }
    }

    /** The space of the cubes that touch the region {@code region} from outside, where they have any. */
    private Long2LongOpenHashMap spaceBeside(long region) {
        Long2LongOpenHashMap space = new Long2LongOpenHashMap();
        int side = XrayRegion.CUBES;
        for (int x = -1; x <= side; x++) {
            for (int y = -1; y <= side; y++) {
                for (int z = -1; z <= side; z++) {
                    if (x >= 0 && x < side && y >= 0 && y < side && z >= 0 && z < side) {
                        continue;
                    }
                    long cube = SectionPos.asLong(
                            SectionPos.x(region) * side + x,
                            SectionPos.y(region) * side + y,
                            SectionPos.z(region) * side + z);
                    long bits = space(
                            Optional.ofNullable(meshes.get(XrayRegion.of(cube))).orElse(Map.of()), cube);
                    if (bits != 0) {
                        space.put(cube, bits);
                    }
                }
            }
        }
        return space;
    }

    private void start(long region) {
        // None when only the ground beside it has changed.
        LongOpenHashSet cubes = Optional.ofNullable(changed.remove(region)).orElseGet(LongOpenHashSet::new);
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
        Long2LongOpenHashMap beside = spaceBeside(region);
        work = work.plus(cubes.size(), 0, 0, 0, 0);
        jobs.add(new Job(
                region,
                cubes,
                beside,
                CompletableFuture.supplyAsync(
                        () -> workOut(cubes, ground, before, beside, palette), Util.backgroundExecutor())));
    }

    /** Runs on a worker thread. */
    private Done workOut(
            Collection<Long> cubes,
            Map<Long, Supplier<short[]>> ground,
            Map<Long, Mesh> before,
            Long2LongOpenHashMap spaceBeside,
            XrayPalette palette) {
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
        XrayRegion.Built built = XrayRegion.build(
                after,
                section -> after.containsKey(section) ? space(after, section) : spaceBeside.get(section),
                anchor,
                palette,
                look);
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
        finds.clear();
        regions.clear();
        heap.close();
        version++;
    }
}
