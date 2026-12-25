package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayFaults;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMine;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayModel;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredCubesPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** What of the explored map's 3D view (#2292) only a test asks for. Render thread. */
public final class ExploredXrayProbe {
    private ExploredXrayProbe() {}

    private static ExploredXray of(ExploredViewScreen screen) {
        return (ExploredXray) field(screen, "xray");
    }

    private static Object field(Object of, String name) {
        try {
            Field field = of.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return Objects.requireNonNull(field.get(of), name);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("could not read the 3D view", failure);
        }
    }

    /** The triangles that the view drew last, 0 before it has drawn. */
    public static int triangles(ExploredViewScreen screen) {
        return of(screen).stats().load().triangles();
    }

    public static boolean isBuilding(ExploredViewScreen screen) {
        return of(screen).isBuilding();
    }

    /** The degrees that the view is turned and tilted, and its distance in blocks. */
    public static float[] look(ExploredViewScreen screen) {
        var camera = of(screen).camera(Vec3.ZERO);
        return new float[] {camera.yaw(), camera.pitch(), camera.distance()};
    }

    /** The colour of the mark of {@code reading}. */
    public static int markColour(Reading reading) {
        return ScannerMap.markColour(ScannerLook.current(), ClientExplored.cell(reading));
    }

    /** Has the next map open as the first one does. */
    public static void forgetHowItWasLeft() {
        try {
            Field left = ExploredViewScreen.class.getDeclaredField("leftIn3d");
            left.setAccessible(true);
            left.setBoolean(null, false);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("could not forget the 3D view", failure);
        }
    }

    public static XrayModel model(ExploredViewScreen screen) {
        return (XrayModel) field(of(screen), "model");
    }

    /** Has the map be of the level {@code level}, as a change of level does. */
    public static void showLevel(ResourceKey<Level> level) {
        ClientExplored.show(level);
    }

    /** Adds {@code mine} to what the client holds of the player's map, as if the server had sent it. */
    public static void learn(ResourceKey<Level> level, XrayMine mine) {
        int before = ClientExplored.readings() - 1;
        List<ExploredCubesPayload.Cube> cubes = new ArrayList<>();
        for (long section : mine.sections()) {
            short[] cells = mine.cube(section).orElseThrow().get();
            for (int i = 0; i < cells.length; i++) {
                cells[i] = (short) (cells[i] == 0 ? 0 : cells[i] + before);
            }
            cubes.add(new ExploredCubesPayload.Cube(section, ExploredProbe.packed(cells)));
        }
        ClientExplored.receive(new ExploredCubesPayload(level, XrayMine.readings(), cubes, false));
    }

    /** Tilts the view by {@code degrees}, to look farther down. */
    public static void tilt(ExploredViewScreen screen, int degrees) {
        of(screen).turn(0, 2 * degrees);
    }

    /** Turns the view by {@code degrees}. */
    public static void turn(ExploredViewScreen screen, int degrees) {
        of(screen).turn(2 * degrees, 0);
    }

    /**
     * Takes the 3D view's buffers away behind its back, as a graphics card that gives none leaves it, and has it drawn
     * from another side.
     */
    public static void refuse(ExploredViewScreen screen) {
        ExploredXray xray = of(screen);
        XrayFaults.loseBuffers(model(screen));
        xray.turn(1, 0);
    }
}
