package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayFaults;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayModel;
import java.lang.reflect.Field;
import java.util.Objects;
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
        XrayFaults.loseBuffers((XrayModel) field(xray, "model"));
        xray.turn(1, 0);
    }
}
