package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.pod.HeardContact;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodListening;
import io.github.pkeppeler.deepcharter.pod.VoidBelow;
import io.github.pkeppeler.deepcharter.pod.VoidBelowTuning;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;

/**
 * What the scanner points at now (#1878, #1392), in world places, so every view of the scan draws the same: the gaps
 * under the pod, the perk's finds and the first colony's vault ({@link ScanSlice#marks}), what a fossil sensor hears,
 * and the lines that name the nearest of those. All of it is live. A mark is drawn at its true place or as an arrow
 * toward it, never somewhere else.
 *
 * <p>A heard contact's place is where it was heard. A find or vault is known only along the scan's plane, so its place
 * is in that plane: a find lies within the bore's spread of it, the vault at any distance beside it.
 *
 * @param lines the lines that name the nearest, the bottom one first
 */
public record ScanMarks(List<Point> points, List<Gap> gaps, List<Line> lines) {
    /** What a {@link Point} marks. */
    public enum Kind {
        FIND,
        VAULT,
        HEARD
    }

    /** A mark on the block {@code pos}, {@code name} under the pointer. */
    public record Point(Kind kind, BlockPos pos, Component name) {}

    /**
     * A gap under the pod (#1392): the open cells it would fall through, {@code top} to {@code bottom} in its column.
     *
     * @param floored whether the floor under {@code bottom} was found within the area
     */
    public record Gap(BlockPos top, BlockPos bottom, boolean floored, boolean landsHard) {}

    public record Line(Component text, int colour) {}

    /** A mark as a view drew it, for the pointer: where, and whether it is an arrow to a place past the scan. */
    record Drawn(ScreenRectangle box, Point point, boolean pastScan) {}

    /** Half a mark's breadth: a mark covers 2 * HALF + 1 pixels each way. */
    private static final int HALF = 2;

    static ScanMarks of(Minecraft client, ScanSlice scanned, List<VoidBelow.Cavity> cavities) {
        ScannerLook look = ScannerLook.current();
        BlockPos origin = scanned.origin();
        Direction facing = scanned.facing();
        List<Point> points = new ArrayList<>();
        for (ScanSlice.Mark mark : scanned.marks()) {
            Kind kind = switch (mark.kind()) {
                case FIND -> Kind.FIND;
                case VAULT -> Kind.VAULT;
            };
            Component name = Component.translatable(
                    kind == Kind.FIND ? "deepcharter.scanner.mark.find" : "deepcharter.scanner.mark.vault");
            points.add(new Point(kind, origin.relative(facing, mark.ahead()).above(mark.up()), name));
        }
        List<Line> lines = new ArrayList<>();
        if (client.player != null && client.player.getVehicle() instanceof PodEntity pod && PodListening.sensed(pod)) {
            List<HeardContact> heard = PodListening.heard(pod);
            for (HeardContact contact : heard) {
                points.add(new Point(
                        Kind.HEARD,
                        contact.pos(),
                        Component.translatable("deepcharter.scanner.mark.heard", heardKind(contact))));
            }
            if (!heard.isEmpty()) {
                HeardContact nearest = heard.getFirst();
                lines.add(new Line(
                        Component.translatable(
                                "deepcharter.scanner.heard", heardKind(nearest), Math.round(nearest.distanceBlocks())),
                        look.finds().heardTextColor()));
            }
        }
        List<Gap> gaps = new ArrayList<>();
        int down = scanned.area().down();
        for (VoidBelow.Cavity cavity : cavities) {
            // The open rows: under the row the drill breaks through on, down to the row over the floor. The reach keeps
            // the top one on the map (VoidBelow.reach).
            int roofUp = -cavity.rowsDown() - 1;
            int floorUp = -cavity.rowsDown() - cavity.fall();
            gaps.add(new Gap(
                    origin.above(roofUp),
                    origin.above(Math.max(-down, floorUp + 1)),
                    // A fall the probe stops reading at has no floor it found to draw.
                    floorUp >= -down && cavity.fall() < VoidBelowTuning.DEFAULT.scanBlocks(),
                    cavity.landsHard()));
        }
        // The nearest fall that lands hard is named at the bottom too, never beside the fall: a label there would hide
        // the cells round the pod's lane, ore included.
        cavities.stream()
                .filter(VoidBelow.Cavity::landsHard)
                .findFirst()
                .ifPresent(cavity -> lines.add(new Line(
                        Component.translatable("deepcharter.scanner.void", cavity.fall()),
                        look.cavity().textColor())));
        return new ScanMarks(points, gaps, lines);
    }

    /**
     * A gap washed and edged down both sides, its floor edged, in a view that draws a block at {@code cellOf}: in the
     * cavity's warning colours where it lands hard, else in the neutral ones.
     */
    static void draw(GuiGraphicsExtractor graphics, Gap gap, Function<BlockPos, ScreenRectangle> cellOf) {
        ScannerLook.Cavity look = ScannerLook.current().cavity();
        int tint = gap.landsHard() ? look.tintColor() : look.softTintColor();
        int edge = gap.landsHard() ? look.edgeColor() : look.softEdgeColor();
        ScreenRectangle top = cellOf.apply(gap.top());
        int bottom = cellOf.apply(gap.bottom()).bottom();
        graphics.fill(top.left(), top.top(), top.right(), bottom, tint);
        graphics.fill(top.left() - 1, top.top(), top.left(), bottom, edge);
        graphics.fill(top.right(), top.top(), top.right() + 1, bottom, edge);
        if (gap.floored()) {
            graphics.fill(top.left() - 1, bottom, top.right() + 1, bottom + 1, edge);
        }
    }

    /**
     * {@code point} over the middle of {@code cell}, or where that lies outside {@code scan} or {@code bounds}, an arrow
     * at their edge that points to it. Empty where the two do not meet, so there is no place for it.
     *
     * @param scan the part of the view the scan is drawn in
     * @param bounds the part of the screen a mark stays inside
     * @param hollow whether it lies off what the view is cut through
     */
    static Optional<Drawn> draw(
            GuiGraphicsExtractor graphics,
            Point point,
            ScreenRectangle cell,
            ScreenRectangle scan,
            ScreenRectangle bounds,
            boolean hollow) {
        ScreenRectangle shown = scan.intersection(bounds);
        if (shown == null) {
            return Optional.empty();
        }
        int atX = cell.left() + cell.width() / 2;
        int atY = cell.top() + cell.height() / 2;
        // How far past what shows the place is, and which way.
        int pastX = atX < shown.left() ? atX - shown.left() : Math.max(0, atX - shown.right() + 1);
        int pastY = atY < shown.top() ? atY - shown.top() : Math.max(0, atY - shown.bottom() + 1);
        int x = within(within(atX, shown.left(), shown.right()), bounds.left(), bounds.right());
        int y = within(within(atY, shown.top(), shown.bottom()), bounds.top(), bounds.bottom());
        int colour = colour(point.kind());
        if (pastX != 0 || pastY != 0) {
            arrow(graphics, x, y, pastX, pastY, colour);
        } else if (hollow) {
            graphics.outline(x - HALF, y - HALF, 2 * HALF + 1, 2 * HALF + 1, colour);
        } else {
            graphics.fill(x - 1, y - 2, x + 2, y + 3, colour);
            graphics.fill(x - 2, y - 1, x + 3, y + 2, colour);
        }
        boolean pastScan = atX < scan.left() || atX >= scan.right() || atY < scan.top() || atY >= scan.bottom();
        return Optional.of(
                new Drawn(new ScreenRectangle(x - HALF, y - HALF, 2 * HALF + 1, 2 * HALF + 1), point, pastScan));
    }

    /** A triangle round ({@code x}, {@code y}) that points the way it is farther {@code pastX} or {@code pastY}. */
    private static void arrow(GuiGraphicsExtractor graphics, int x, int y, int pastX, int pastY, int colour) {
        boolean across = Math.abs(pastX) >= Math.abs(pastY);
        int way = Integer.signum(across ? pastX : pastY);
        for (int step = 0; step <= HALF; step++) {
            // From the base, the widest, to the point.
            int along = way * (step - 1);
            int half = HALF - step;
            if (across) {
                graphics.fill(x + along, y - half, x + along + 1, y + half + 1, colour);
            } else {
                graphics.fill(x - half, y + along, x + half + 1, y + along + 1, colour);
            }
        }
    }

    static int colour(Kind kind) {
        ScannerLook.Finds look = ScannerLook.current().finds();
        return switch (kind) {
            case FIND -> look.glintColor();
            case VAULT -> look.vaultMarkColor();
            case HEARD -> look.heardMarkColor();
        };
    }

    /** {@code value} kept far enough inside {@code from} to {@code to} (exclusive) for a whole mark. */
    private static int within(int value, int from, int to) {
        return Math.clamp(value, from + HALF, Math.max(from + HALF, to - HALF - 1));
    }

    /**
     * The kind the line names: ours by a short scanner word ("DRIFTER"), which their entity types have no name for,
     * and anything else by its own name in capitals, so the line never shows a raw key.
     */
    private static Component heardKind(HeardContact contact) {
        Identifier id = EntityType.getKey(contact.type());
        String fallback = contact.type().getDescription().getString().toUpperCase(Locale.ROOT);
        return id.getNamespace().equals(DeepCharter.MOD_ID)
                ? Component.translatableWithFallback("deepcharter.scanner.heard_kind." + id.getPath(), fallback)
                : Component.literal(fallback);
    }

    /** The ridden pod's marks now, over the scan {@link ScannerHud} holds. */
    public static Optional<ScanMarks> current() {
        ScanSlice scanned = ScannerHud.slice();
        return scanned == null
                ? Optional.empty()
                : Optional.of(of(Minecraft.getInstance(), scanned, ScannerHud.gaps()));
    }
}
