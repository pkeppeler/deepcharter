package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayCamera;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayModel;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayOre;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayOreFile;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayPalette;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayStats;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayView;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.client.theme.XrayLook;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredSection;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The explored map in 3D (#2292), in the large view of {@link ExploredViewScreen}: where it is looked at from, and what
 * of the mine lies under the pointer. It is made from what {@link ClientExplored} holds and keeps up with it. The
 * screen keeps the place in the middle, which the flat views share. Lengths are GUI pixels.
 */
final class ExploredXray implements ClientExplored.Watcher {
    private static final float NEAREST = 12;
    private static final float FARTHEST = 6000;

    /** How much nearer one step of the wheel goes. */
    private static final double STEP = 1.25;

    /** Degrees turned for each pixel dragged. */
    private static final float TURN = 0.5f;

    private static final float STEEPEST = 89;

    /** The first look: from the south-west and a little above, so that a shaft and its side tunnels both show. */
    private static final float FIRST_YAW = 30;

    private static final float FIRST_PITCH = 25;

    /** Blocks past a cave's edge in which a tunnel is what the pointer means, as it shows through the cave. */
    private static final int THROUGH = 64;

    /** How far round the pointer a tunnel or a mark is found, as from afar they are a pixel wide. */
    private static final int[] REACHES = {2, 4};

    /** As far from the middle of a find's mark as it is found. */
    private static final double FIND_REACH = 4;

    /** Blocks behind the wall of a tunnel at which a find still shows, as its mark stands out of it. */
    private static final double BEHIND = 4;

    // As it was left, until the game closes.
    private static float yaw = FIRST_YAW;
    private static float pitch = FIRST_PITCH;
    private static float distance = 100;
    private @Nullable XrayModel model;
    /** Whether an earlier model was refused: it is not tried again while the map is open. */
    private boolean refused;

    private Optional<AABB> ground = Optional.empty();
    private XrayStats stats = new XrayStats();
    private Optional<Look> last = Optional.empty();

    /** What was under the pointer, until anything of it changes. */
    private record Look(XrayCamera camera, double x, double y, int version, XrayOre ore, Optional<BlockPos> found) {}

    /** The palette, and what it was made from: how many numbers there were, and the theme. */
    private record Colours(int readings, ScannerLook look, XrayPalette palette) {}

    private @Nullable Colours colours;

    private final XrayModel.Source source = new XrayModel.Source() {
        @Override
        public Optional<Supplier<short[]>> cube(long section) {
            return ClientExplored.cellsLater(section, readings());
        }

        @Override
        public XrayPalette palette() {
            return ExploredXray.this.palette();
        }
    };

    private List<Optional<Reading>> readings = List.of();

    private List<Optional<Reading>> readings() {
        if (readings.size() != ClientExplored.numbers()) {
            readings = ClientExplored.readingsNow();
        }
        return readings;
    }

    private XrayPalette palette() {
        ScannerLook look = ScannerLook.current();
        Colours known = colours;
        if (known == null || known.readings() != ClientExplored.numbers() || known.look() != look) {
            known = new Colours(ClientExplored.numbers(), look, palette(look));
            colours = known;
        }
        return known.palette();
    }

    private XrayPalette palette(ScannerLook look) {
        ByteArrayList codes = new ByteArrayList();
        ByteArrayList marks = new ByteArrayList();
        IntArrayList used = new IntArrayList();
        for (int number = 0; number < readings().size(); number++) {
            Optional<Reading> reading = readings().get(number);
            byte code = reading.isEmpty() ? XrayPalette.UNKNOWN : code(reading.get(), ClientExplored.isCrews(number));
            int place = 0;
            if (XrayPalette.isPoint(code)) {
                int colour = ScannerMap.markColour(look, ClientExplored.cell(reading.orElseThrow()));
                place = used.indexOf(colour);
                if (place < 0) {
                    place = used.size();
                    used.add(colour);
                }
            }
            codes.add(code);
            marks.add((byte) place);
        }
        return new XrayPalette(codes, marks, used);
    }

    private static byte code(Reading reading, boolean crews) {
        return switch (reading.kind()) {
            case OPEN -> XrayPalette.CAVE;
            case VISITED -> crews ? XrayPalette.CREW : XrayPalette.TUNNEL;
            case ROCK -> XrayPalette.ROCK;
            case LAVA_NEAR -> reading.state().isAir() ? XrayPalette.CAVE : XrayPalette.ROCK;
            case LAVA -> XrayPalette.LAVA;
            case ORE -> XrayPalette.ORE;
            case GAS -> XrayPalette.GAS;
            case FIND_GLINT, CAVE_GLINT, FIND -> XrayPalette.FIND;
        };
    }

    /** Goes as near as a block in the middle of a view {@code height} high fills {@code pixels}. */
    void scaleTo(double height, double pixels) {
        distance = Mth.clamp(XrayCamera.distance(height, pixels), NEAREST, FARTHEST);
    }

    /** Begins to draw the mine, what is nearest {@code middle} first. */
    void open(Vec3 middle) {
        if (model == null && !refused) {
            stats = new XrayStats();
            build(middle);
            ClientExplored.watch(this);
        }
    }

    private void build(Vec3 middle) {
        XrayModel built = new XrayModel(source, BlockPos.containing(middle), XrayLook.current());
        LongOpenHashSet sections = ClientExplored.sections();
        built.begin(sections, middle);
        model = built;
        ground = Optional.empty();
        sections.forEach(this::include);
        last = Optional.empty();
    }

    @Override
    public void arrived(BlockPos corner) {
        if (model != null) {
            model.arrived(SectionPos.asLong(corner));
            include(SectionPos.asLong(corner));
        }
    }

    private void include(long section) {
        SectionPos at = SectionPos.of(section);
        AABB cube = new AABB(at.origin()).expandTowards(15, 15, 15);
        ground = Optional.of(ground.map(known -> known.minmax(cube)).orElse(cube));
    }

    /** The box round the known ground, or empty while there is none. */
    Optional<AABB> ground() {
        return ground;
    }

    @Override
    public void forget() {
        if (model != null) {
            boolean refused = model.isRefused();
            model.close();
            if (!refused) {
                build(Vec3.atLowerCornerOf(model.anchor()));
            }
        }
    }

    /** Lets go of all it holds. */
    void close() {
        if (model != null) {
            ClientExplored.unwatch(this);
            if (stats.frames()[0] > 0) {
                DeepCharter.LOGGER.info("{}; {}", stats.line(), model.work());
            }
            refused = model.isRefused();
            model.close();
            model = null;
            last = Optional.empty();
            XrayView.letGo();
        }
    }

    /** Whether it cannot be drawn on this machine. */
    boolean isRefused() {
        return refused || (model != null && model.isRefused());
    }

    /** Whether some of the known ground is not drawn yet. */
    boolean isBuilding() {
        return model != null && !model.isWhole();
    }

    XrayStats stats() {
        return stats;
    }

    XrayCamera camera(Vec3 middle) {
        return new XrayCamera(middle, yaw, pitch, distance);
    }

    void draw(GuiGraphicsExtractor graphics, Vec3 middle, ScreenRectangle bounds) {
        if (model != null) {
            if (model.look() != XrayLook.current()) {
                // The resource packs have been read again: the colours lie in the buffers.
                forget();
            }
            XrayView.draw(graphics, model, camera(middle), XrayOreFile.shared().ore(), stats, bounds);
        }
    }

    void turn(double dragX, double dragY) {
        yaw = Mth.wrapDegrees(yaw + (float) dragX * TURN);
        pitch = Mth.clamp(pitch + (float) dragY * TURN, -STEEPEST, STEEPEST);
    }

    /** The middle after a drag: the place that was under the pointer stays under it. */
    Vec3 panned(Vec3 middle, double dragX, double dragY, double height) {
        XrayCamera camera = camera(middle);
        double blocks = 1 / XrayCamera.pixelsABlock(height, distance);
        return middle.add(camera.right().scale(-dragX * blocks)).add(camera.up().scale(dragY * blocks));
    }

    /**
     * Goes {@code steps} of the wheel nearer, and answers the middle after it: the place under the pointer, {@code x}
     * and {@code y} from the view's middle, stays there.
     */
    Vec3 zoomed(Vec3 middle, int steps, double x, double y, double height) {
        float before = distance;
        distance = Mth.clamp((float) (distance * Math.pow(STEP, -steps)), NEAREST, FARTHEST);
        return panned(middle, -x * (before / distance - 1), -y * (before / distance - 1), height);
    }

    /**
     * What is seen at the pointer, {@code x} and {@code y} from the middle of a view {@code height} high: a find, whose
     * mark shows from any distance; a tunnel, lava or another mark there or just beside it; else a cave, else the known
     * ground.
     */
    Optional<BlockPos> at(Vec3 middle, double x, double y, double height) {
        XrayModel drawn = model;
        if (drawn == null || drawn.isRefused()) {
            return Optional.empty();
        }
        XrayCamera camera = camera(middle);
        XrayOre ore = XrayOreFile.shared().ore();
        Look now = new Look(camera, x, y, drawn.version(), ore, Optional.empty());
        if (last.filter(look -> look.camera().equals(camera)
                        && look.x() == x
                        && look.y() == y
                        && look.version() == now.version()
                        && look.ore() == ore)
                .isEmpty()) {
            last = Optional.of(new Look(camera, x, y, now.version(), ore, find(drawn, camera, ore, x, y, height)));
        }
        return last.flatMap(Look::found);
    }

    private Optional<BlockPos> find(
            XrayModel drawn, XrayCamera camera, XrayOre ore, double x, double y, double height) {
        Hit straight = ray(drawn, camera, ore, x, y, height);
        Optional<BlockPos> find = findAt(drawn, camera, straight, x, y, height);
        if (find.isPresent()) {
            return find;
        }
        if (straight.solid().isPresent()) {
            return straight.solid();
        }
        for (int reach : REACHES) {
            for (int side = 0; side < 8; side++) {
                double angle = side * Math.PI / 4;
                Optional<BlockPos> beside = ray(
                                drawn, camera, ore, x + reach * Math.cos(angle), y + reach * Math.sin(angle), height)
                        .solid();
                if (beside.isPresent()) {
                    return beside;
                }
            }
        }
        return straight.cave().or(straight::rock);
    }

    /** The find whose mark lies nearest the pointer, if one is under it and no tunnel or lava lies before it. */
    private Optional<BlockPos> findAt(
            XrayModel drawn, XrayCamera camera, Hit straight, double x, double y, double height) {
        XrayCamera.Sight sight = camera.sight();
        double hidden = straight.solid()
                .filter(pos -> codeOf(pos) != XrayPalette.ORE && codeOf(pos) != XrayPalette.GAS)
                .map(pos -> sight.away(Vec3.atCenterOf(pos)) + BEHIND)
                .orElse(Double.MAX_VALUE);
        BlockPos[] best = new BlockPos[1];
        double[] least = {FIND_REACH * FIND_REACH};
        drawn.eachFind(pos -> {
            Vec3 middle = Vec3.atCenterOf(pos);
            sight.seen(middle, height).ifPresent(at -> {
                double from = Mth.square(at.x - x) + Mth.square(at.y - y);
                if (from < least[0] && sight.away(middle) < hidden) {
                    least[0] = from;
                    best[0] = pos;
                }
            });
        });
        return Optional.ofNullable(best[0]).map(this::nearestFind);
    }

    /** The find that the mark in the middle of some at {@code mark} stands for, as that block may be none itself. */
    private BlockPos nearestFind(BlockPos mark) {
        for (BlockPos pos : BlockPos.withinManhattan(mark, 9)) {
            if (codeOf(pos) == XrayPalette.FIND) {
                return pos.immutable();
            }
        }
        return mark;
    }

    private int codeOf(BlockPos pos) {
        short[] cells = ClientExplored.cells(SectionPos.asLong(pos));
        return cells == null
                ? XrayPalette.UNKNOWN
                : palette().codes().getByte(cells[ExploredSection.index(pos.getX(), pos.getY(), pos.getZ())]);
    }

    /** The first of each that a ray meets; a tunnel or mark only as far past a cave as one looks through it. */
    private record Hit(Optional<BlockPos> solid, Optional<BlockPos> cave, Optional<BlockPos> rock) {}

    private Hit ray(XrayModel drawn, XrayCamera camera, XrayOre ore, double x, double y, double height) {
        Vec3 eye = camera.eye();
        Vec3 way = camera.through(x, y, height);
        double end = 2.0 * distance + 2 * THROUGH;
        BlockPos cave = null;
        BlockPos rock = null;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (double far = 1; far < end; ) {
            Vec3 at = eye.add(way.scale(far));
            pos.set(at.x, at.y, at.z);
            short[] cells = ClientExplored.cells(SectionPos.asLong(pos));
            if (cells == null) {
                far = past(at, way, far, 16);
                continue;
            }
            int number = cells[ExploredSection.index(pos.getX(), pos.getY(), pos.getZ())];
            int code = palette().codes().getByte(number);
            if (isShown(drawn, ore, code, pos, height, far)) {
                return new Hit(Optional.of(pos.immutable()), Optional.ofNullable(cave), Optional.ofNullable(rock));
            }
            if (code == XrayPalette.CAVE && cave == null) {
                cave = pos.immutable();
                end = Math.min(end, far + THROUGH);
            } else if (code != XrayPalette.UNKNOWN && code != XrayPalette.ORE && rock == null) {
                // Ore that is not shown is not told of either.
                rock = pos.immutable();
            }
            far = past(at, way, far, 1);
        }
        return new Hit(Optional.empty(), Optional.ofNullable(cave), Optional.ofNullable(rock));
    }

    private static boolean isShown(XrayModel drawn, XrayOre ore, int code, BlockPos pos, double height, double far) {
        return switch (code) {
            case XrayPalette.TUNNEL, XrayPalette.CREW, XrayPalette.LAVA -> true;
            case XrayPalette.FIND -> true;
            case XrayPalette.GAS -> isWide(height, far);
            case XrayPalette.ORE ->
                isWide(height, far)
                        && switch (ore) {
                            case ALL -> true;
                            case NEAR -> drawn.isNearSpace(pos);
                            case NONE -> false;
                        };
            default -> false;
        };
    }

    /** Whether a block {@code far} off is wide enough to be made out as a mark. */
    private static boolean isWide(double height, double far) {
        return XrayCamera.pixelsABlock(height, far) >= 1;
    }

    /** How far along the ray it leaves the cube of {@code side} blocks that {@code at} lies in, and a little more. */
    private static double past(Vec3 at, Vec3 way, double far, int side) {
        double least = Math.min(past(at.x, way.x, side), Math.min(past(at.y, way.y, side), past(at.z, way.z, side)));
        return far + least + 1.0e-3;
    }

    private static double past(double at, double way, int side) {
        if (Math.abs(way) < 1.0e-9) {
            return Double.MAX_VALUE;
        }
        double into = at - Math.floor(at / side) * side;
        return (way > 0 ? side - into : into) / Math.abs(way);
    }

    /** Where {@code place} is seen from the view's middle, or empty when it is behind the eye. */
    Optional<Vec2> seen(Vec3 middle, Vec3 place, double height) {
        return camera(middle).seen(place, height);
    }

    /** The ends of what is seen of the line from {@code one} to {@code other}, from the view's middle. */
    Optional<List<Vec2>> line(Vec3 middle, Vec3 one, Vec3 other, double height) {
        return camera(middle).line(one, other, height);
    }

    /** The compass point the view looks towards, 0 for north and on by eighths of a turn. */
    int heading() {
        return Math.floorMod(Math.round(yaw / 45), 8);
    }
}
