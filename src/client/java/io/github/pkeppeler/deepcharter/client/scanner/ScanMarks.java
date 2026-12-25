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
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;

/**
 * What the scanner points at now (#1878, #1392), in world places, so every view of the scan draws the same: the gaps
 * under the pod, the perk's finds and the first colony's vault ({@link ScanSlice#marks}), what a fossil sensor hears,
 * and the lines that name the nearest of those. All of it is live. A mark is drawn at its true place or as an arrow
 * toward it, never somewhere else, but for a place whose side is not known. {@link FlatScanMarks} draws them in the
 * flat views.
 *
 * <p>A heard contact's place is where it was heard. A find or vault is known only along the scan's plane, so its place
 * is in that plane. A find lies within the bore's spread of it, which is near enough to count as in it. The vault may
 * be any distance beside it, so it says that its side is unknown ({@link Point#sideUnknown}).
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

    /**
     * A mark on the block {@code pos}, {@code name} under the pointer.
     *
     * @param sideUnknown whether {@code pos} is only how far ahead and how deep the thing is, not how far to the side:
     *     no view gives its distance from the pod
     * @param pastScan whether {@code pos} is ahead of, behind, over or under all the cells the scan reads, so no view
     *     gives its distance or depth: the scanner only points that way. Never so of a heard contact, which the listener
     *     places itself
     */
    public record Point(Kind kind, BlockPos pos, boolean sideUnknown, boolean pastScan, Component name) {}

    /**
     * A gap under the pod (#1392): the open cells it would fall through, {@code top} to {@code bottom} in its column.
     *
     * @param floored whether the floor under {@code bottom} was found within the area
     */
    public record Gap(BlockPos top, BlockPos bottom, boolean floored, boolean landsHard) {}

    public record Line(Component text, int colour) {}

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
            BlockPos place = origin.relative(facing, mark.ahead()).above(mark.up());
            boolean past = !scanned.area().contains(mark.ahead(), mark.up());
            points.add(new Point(kind, place, kind == Kind.VAULT, past, name));
        }
        List<Line> lines = new ArrayList<>();
        if (client.player != null && client.player.getVehicle() instanceof PodEntity pod && PodListening.sensed(pod)) {
            List<HeardContact> heard = PodListening.heard(pod);
            for (HeardContact contact : heard) {
                points.add(new Point(
                        Kind.HEARD,
                        contact.pos(),
                        false,
                        false,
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

    static int colour(Kind kind) {
        ScannerLook.Finds look = ScannerLook.current().finds();
        return switch (kind) {
            case FIND -> look.glintColor();
            case VAULT -> look.vaultMarkColor();
            case HEARD -> look.heardMarkColor();
        };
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
