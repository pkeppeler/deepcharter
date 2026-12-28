package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;

/** What the scanner draws a cell of rock with, for the tests. Render thread. */
public final class ScannerSpritesProbe {
    private ScannerSpritesProbe() {}

    /** The textures of the cell at the edge of a scan of {@code ground} round {@code origin}, on the pod's own row. */
    public static List<String> beside(BlockGetter ground, BlockPos origin) {
        ScanSlice scan =
                ScanSlice.scan(ground, origin, Direction.EAST, 2, Chassis.MOLE, Set.of(), ScanSlice.FindReach.NONE);
        int ahead = scan.area().halfWidth();
        return ScannerSprites.of(scan, scan.cell(ahead, 0), ahead, 0).stream()
                .map(sprite -> sprite.contents().name().getPath())
                .toList();
    }
}
