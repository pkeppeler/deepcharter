package io.github.pkeppeler.deepcharter.client.scanner.xray;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import java.lang.reflect.Field;
import java.util.List;

/** What the 3D view of the mine (#2292) holds, and how it is left on a machine that cannot draw it. Render thread. */
public final class XrayFaults {
    private XrayFaults() {}

    /** Takes the buffers of {@code model} away behind its back. */
    public static void loseBuffers(XrayModel model) {
        model.heap().buffers().forEach(GpuBuffer::close);
    }

    public static int buffers(XrayModel model) {
        return model.heap().buffers().size();
    }

    /** What the drawing still holds: its textures, its timer, its numbers and the mine it drew last. */
    public static List<String> held() {
        try {
            Field at = XrayView.class.getDeclaredField("renderer");
            at.setAccessible(true);
            Object renderer = at.get(null);
            return List.of("target", "timer", "projectionBuffer", "shown").stream()
                    .filter(name -> isHeld(renderer, name))
                    .toList();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("could not read the renderer", failure);
        }
    }

    private static boolean isHeld(Object renderer, String name) {
        try {
            Field field = XrayRenderer.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(renderer) != null;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("could not read " + name, failure);
        }
    }
}
