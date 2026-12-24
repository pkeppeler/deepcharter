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
 * and the lines that name the nearest of those. All of it is live: a view shows it with its scan of now, never as
 * remembered ground.
 *
 * <p>A find or vault has no place beside the scan's plane, so its place is in that plane; a heard contact's is where it
 * was heard.
 */
record ScanMarks(List<Point> points, List<Gap> gaps, List<Line> lines) {
    /** A mark of {@code colour} on the block {@code pos}. */
    record Point(BlockPos pos, int colour) {}

    /**
     * A gap under the pod (#1392): the open cells it would fall through, {@code top} to {@code bottom} in its column.
     * One that lands hard is in the cavity's warning colours, one that lands soft in the neutral colours.
     *
     * @param floored whether the floor under {@code bottom} was found within the area
     */
    record Gap(BlockPos top, BlockPos bottom, boolean floored, int tint, int edge) {}

    record Line(Component text, int colour) {}

    static ScanMarks of(Minecraft client, ScanSlice scanned, List<VoidBelow.Cavity> cavities) {
        ScannerLook look = ScannerLook.current();
        BlockPos origin = scanned.origin();
        Direction facing = scanned.facing();
        List<Point> points = new ArrayList<>();
        for (ScanSlice.Mark mark : scanned.marks()) {
            int colour = switch (mark.kind()) {
                case FIND -> look.finds().glintColor();
                case VAULT -> look.finds().vaultMarkColor();
            };
            points.add(new Point(origin.relative(facing, mark.ahead()).above(mark.up()), colour));
        }
        List<Line> lines = new ArrayList<>();
        if (client.player != null && client.player.getVehicle() instanceof PodEntity pod && PodListening.sensed(pod)) {
            List<HeardContact> heard = PodListening.heard(pod);
            for (HeardContact contact : heard) {
                points.add(new Point(contact.pos(), look.finds().heardMarkColor()));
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
            boolean hard = cavity.landsHard();
            gaps.add(new Gap(
                    origin.above(roofUp),
                    origin.above(Math.max(-down, floorUp + 1)),
                    // A fall the probe stops reading at has no floor it found to draw.
                    floorUp >= -down && cavity.fall() < VoidBelowTuning.DEFAULT.scanBlocks(),
                    hard ? look.cavity().tintColor() : look.cavity().softTintColor(),
                    hard ? look.cavity().edgeColor() : look.cavity().softEdgeColor()));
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

    /** A gap washed and edged down both sides, its floor edged, in a view that draws a block at {@code cellOf}. */
    static void draw(GuiGraphicsExtractor graphics, Gap gap, Function<BlockPos, ScreenRectangle> cellOf) {
        ScreenRectangle top = cellOf.apply(gap.top());
        int bottom = cellOf.apply(gap.bottom()).bottom();
        graphics.fill(top.left(), top.top(), top.right(), bottom, gap.tint());
        graphics.fill(top.left() - 1, top.top(), top.left(), bottom, gap.edge());
        graphics.fill(top.right(), top.top(), top.right() + 1, bottom, gap.edge());
        if (gap.floored()) {
            graphics.fill(top.left() - 1, bottom, top.right() + 1, bottom + 1, gap.edge());
        }
    }

    /**
     * {@code point} over the middle of {@code cell}, kept inside {@code shown}: a mark beyond what shows is drawn at
     * its edge, so it points the way. Hollow, it is a place off what the view is cut through. Answers where it was
     * drawn.
     */
    static ScreenRectangle draw(
            GuiGraphicsExtractor graphics, Point point, ScreenRectangle cell, ScreenRectangle shown, boolean hollow) {
        int x = within(cell.left() + cell.width() / 2, shown.left() + 2, shown.right() - 3);
        int y = within(cell.top() + cell.height() / 2, shown.top() + 2, shown.bottom() - 3);
        if (hollow) {
            graphics.outline(x - 2, y - 2, 5, 5, point.colour());
        } else {
            graphics.fill(x - 1, y - 2, x + 2, y + 3, point.colour());
            graphics.fill(x - 2, y - 1, x + 3, y + 2, point.colour());
        }
        return new ScreenRectangle(x - 2, y - 2, 5, 5);
    }

    private static int within(int value, int low, int high) {
        return Math.clamp(value, low, Math.max(low, high));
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
    static Optional<ScanMarks> current() {
        ScanSlice scanned = ScannerHud.slice();
        return scanned == null
                ? Optional.empty()
                : Optional.of(of(Minecraft.getInstance(), scanned, ScannerHud.gaps()));
    }
}
