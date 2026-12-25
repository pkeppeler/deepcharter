package io.github.pkeppeler.deepcharter.client.scanner.xray;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMesher.Face;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMesher.Mesh;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMesher.Point;
import io.github.pkeppeler.deepcharter.client.theme.XrayLook;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import java.nio.ByteBuffer;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;
import java.util.function.LongUnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.system.MemoryUtil;

/**
 * The part of the 3D view (#2292) that is worked out in one go, {@value #CUBES} cubes a side: its shapes on the
 * graphics card, one kind after the other.
 */
final class XrayRegion {
    static final int CUBES = 8;
    static final int BLOCKS = CUBES * XrayMesher.SIDE;

    /** A corner is its place, three floats, and its colour, four bytes: the game's own format for coloured shapes. */
    static final int QUAD_BYTES = 4 * 16;

    /** What is drawn alike. A view draws a region's near or its far ones, and always the shell. */
    enum Layer {
        NEAR_SOLID,
        NEAR_CAVES,
        FAR_SOLID,
        FAR_CAVES,
        /** What was dug, over the far shapes. */
        TRAIL,
        SHELL,
        /** Ore near open space, and the rest. */
        NEAR_ORE,
        NEAR_DEEP_ORE,
        FAR_ORE,
        FAR_DEEP_ORE,
        NEAR_GAS,
        FAR_GAS,
        FINDS
    }

    private record Part(int first, int quads) {}

    /** What a worker made of a region: the bytes for the buffer, which whoever takes it uploads or frees. */
    record Built(ByteBuffer bytes, Map<Layer, Part> parts) {
        void free() {
            MemoryUtil.memFree(bytes);
        }
    }

    private final XrayHeap.Place place;
    private final Map<Layer, Part> parts;

    private XrayRegion(XrayHeap.Place place, Map<Layer, Part> parts) {
        this.place = place;
        this.parts = parts;
    }

    /** A region's place among the regions, as {@link SectionPos#asLong} packs one. */
    static long of(long section) {
        return SectionPos.asLong(
                Math.floorDiv(SectionPos.x(section), CUBES),
                Math.floorDiv(SectionPos.y(section), CUBES),
                Math.floorDiv(SectionPos.z(section), CUBES));
    }

    /** The middle of the region {@code region}, in world blocks. */
    static Vec3 middle(long region) {
        double half = BLOCKS / 2.0;
        return new Vec3(
                SectionPos.x(region) * BLOCKS + half,
                SectionPos.y(region) * BLOCKS + half,
                SectionPos.z(region) * BLOCKS + half);
    }

    /**
     * Lays out the shapes of {@code cubes}, by their sections, with every place from {@code anchor}. Any thread.
     *
     * @param spaceOf the {@link XraySpace} bits of a cube, of this region or beside it
     */
    static Built build(
            Map<Long, Mesh> cubes, LongUnaryOperator spaceOf, BlockPos anchor, XrayPalette palette, XrayLook look) {
        Map<Long, Ore> ores = new HashMap<>();
        int quads = 0;
        for (Map.Entry<Long, Mesh> cube : cubes.entrySet()) {
            Mesh mesh = cube.getValue();
            Ore ore = Ore.of(mesh.ore(), new XraySpace(cube.getKey(), spaceOf));
            ores.put(cube.getKey(), ore);
            quads += mesh.near().size() + mesh.far().size() + mesh.shell().size();
            quads += mesh.trail().size() + 2 * mesh.gas().size() + mesh.finds().size() + ore.size();
        }
        ByteBuffer bytes = MemoryUtil.memAlloc(Math.max(quads, 1) * QUAD_BYTES);
        try {
            return new Built(bytes, layOut(bytes, cubes, ores, anchor, palette, look));
        } catch (RuntimeException e) {
            MemoryUtil.memFree(bytes);
            throw e;
        }
    }

    /** Fills {@code bytes}, and answers which layer lies where. */
    private static Map<Layer, Part> layOut(
            ByteBuffer bytes,
            Map<Long, Mesh> cubes,
            Map<Long, Ore> ores,
            BlockPos anchor,
            XrayPalette palette,
            XrayLook look) {
        Map<Layer, Part> parts = new EnumMap<>(Layer.class);
        for (Layer layer : Layer.values()) {
            int first = bytes.position() / QUAD_BYTES;
            cubes.forEach((section, mesh) -> {
                BlockPos corner = SectionPos.of(section).origin().subtract(anchor);
                Ore ore = Objects.requireNonNull(ores.get(section), "gathered for each cube");
                IntUnaryOperator ofMark = palette.colours()::getInt;
                switch (layer) {
                    case NEAR_SOLID -> faces(bytes, mesh.near(), corner, look, code -> code != XrayPalette.CAVE);
                    case NEAR_CAVES -> faces(bytes, mesh.near(), corner, look, code -> code == XrayPalette.CAVE);
                    case FAR_SOLID -> faces(bytes, mesh.far(), corner, look, code -> code != XrayPalette.CAVE);
                    case FAR_CAVES -> faces(bytes, mesh.far(), corner, look, code -> code == XrayPalette.CAVE);
                    case TRAIL -> points(bytes, mesh.trail(), corner, code -> whole(look, code));
                    case SHELL -> faces(bytes, mesh.shell(), corner, look, _ -> true);
                    case NEAR_GAS -> points(bytes, mesh.gas(), corner, ofMark);
                    case FAR_GAS -> points(bytes, XrayMesher.gathered(mesh.gas(), XrayMesher.SIDE), corner, ofMark);
                    case FINDS -> points(bytes, mesh.finds(), corner, ofMark);
                    case NEAR_ORE -> points(bytes, ore.near(), corner, ofMark);
                    case NEAR_DEEP_ORE -> points(bytes, ore.nearDeep(), corner, ofMark);
                    case FAR_ORE -> points(bytes, ore.far(), corner, ofMark);
                    case FAR_DEEP_ORE -> points(bytes, ore.farDeep(), corner, ofMark);
                }
            });
            parts.put(layer, new Part(first, bytes.position() / QUAD_BYTES - first));
        }
        bytes.flip();
        return parts;
    }

    /** A cube's marks near open space and the deep rest, each for a near view and gathered for a far one. */
    private record Ore(IntList near, IntList nearDeep, IntList far, IntList farDeep) {
        static Ore of(IntList marks, XraySpace space) {
            IntList near = new IntArrayList();
            IntList deep = new IntArrayList();
            for (int i = 0; i < marks.size(); i++) {
                int mark = marks.getInt(i);
                (space.isNear(Point.x(mark), Point.y(mark), Point.z(mark)) ? near : deep).add(mark);
            }
            return new Ore(
                    near, deep, XrayMesher.gathered(near, XrayMesher.SIDE), XrayMesher.gathered(deep, XrayMesher.SIDE));
        }

        int size() {
            return near.size() + nearDeep.size() + far.size() + farDeep.size();
        }
    }

    private static void faces(ByteBuffer bytes, IntList faces, BlockPos corner, XrayLook look, IntPredicate wanted) {
        for (int i = 0; i < faces.size(); i++) {
            int face = faces.getInt(i);
            if (!wanted.test(Face.code(face))) {
                continue;
            }
            Direction direction = Direction.from3DDataValue(Face.direction(face));
            int colour = colour(look, Face.code(face), direction);
            boolean positive = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE;
            // A face shows on the side its corners turn left on, which is the outer one. The two axes of a layer across
            // x or y turn the other way from those across z.
            boolean flipped = positive != (direction.getAxis() == Direction.Axis.Z);
            for (int at = 0; at < 4; at++) {
                int round = flipped ? 3 - at : at;
                int u = round == 1 || round == 2 ? Face.wide(face) : 0;
                int v = round >= 2 ? Face.high(face) : 0;
                int along = positive ? 1 : 0;
                corner(
                        bytes,
                        corner.getX() + Face.x(face) + XrayMesher.x(direction, along, u, v),
                        corner.getY() + Face.y(face) + XrayMesher.y(direction, along, u, v),
                        corner.getZ() + Face.z(face) + XrayMesher.z(direction, along, u, v),
                        colour);
            }
        }
    }

    private static void points(ByteBuffer bytes, IntList points, BlockPos corner, IntUnaryOperator colourOf) {
        for (int i = 0; i < points.size(); i++) {
            int point = points.getInt(i);
            // Its size goes to the shader in place of the alpha.
            int whole = colourOf.applyAsInt(Point.colour(point));
            int colour = ARGB.color(Point.halves(point), whole); // colour-ok: the palette's
            for (int at = 0; at < 4; at++) {
                corner(
                        bytes,
                        corner.getX() + Point.x(point) + 0.5f,
                        corner.getY() + Point.y(point) + 0.5f,
                        corner.getZ() + Point.z(point) + 0.5f,
                        colour);
            }
        }
    }

    private static void corner(ByteBuffer bytes, float x, float y, float z, int colour) {
        bytes.putFloat(x).putFloat(y).putFloat(z);
        bytes.put((byte) ARGB.red(colour)).put((byte) ARGB.green(colour));
        bytes.put((byte) ARGB.blue(colour)).put((byte) ARGB.alpha(colour));
    }

    /** The colour of {@code code} before it is shaded. */
    private static int whole(XrayLook look, int code) {
        return switch (code) {
            case XrayPalette.TUNNEL -> look.tunnelColor();
            case XrayPalette.CREW -> look.crewColor();
            case XrayPalette.LAVA -> look.lavaColor();
            case XrayPalette.CAVE -> look.caveColor();
            case XrayPalette.OPEN_END -> look.openEndColor();
            default -> look.shellColor();
        };
    }

    private static int colour(XrayLook look, int code, Direction direction) {
        int whole = whole(look, code);
        int percent = switch (direction) {
            case UP -> look.topPercent();
            case DOWN -> look.bottomPercent();
            case NORTH, SOUTH -> look.sidePercent();
            case WEST, EAST -> look.otherSidePercent();
        };
        int shaded = ARGB.scaleRGB(whole, percent / 100f);
        return ARGB.color(ARGB.alpha(whole), shaded); // colour-ok: the theme's
    }

    /** Puts {@code built} on the graphics card and frees it, or answers empty where it has no shape. Render thread. */
    static Optional<XrayRegion> upload(Built built, XrayHeap heap) {
        try {
            return built.bytes().hasRemaining()
                    ? Optional.of(new XrayRegion(heap.put(built.bytes()), built.parts()))
                    : Optional.empty();
        } finally {
            built.free();
        }
    }

    GpuBuffer buffer() {
        return place.buffer();
    }

    int quads(Layer layer) {
        return part(layer).quads();
    }

    /** The first corner of {@code layer} in the buffer. */
    int firstCorner(Layer layer) {
        return Math.toIntExact(4 * (place.offset() / QUAD_BYTES + part(layer).first()));
    }

    private Part part(Layer layer) {
        return Objects.requireNonNull(parts.get(layer), "built with every layer");
    }

    int mostQuads() {
        return parts.values().stream().mapToInt(Part::quads).max().orElse(0);
    }

    void close() {
        place.free();
    }
}
