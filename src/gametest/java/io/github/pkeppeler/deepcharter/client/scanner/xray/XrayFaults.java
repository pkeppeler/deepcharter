package io.github.pkeppeler.deepcharter.client.scanner.xray;

import com.mojang.renderpearl.api.buffers.GpuBuffer;

/** Leaves the 3D view of the mine (#2292) as a machine that cannot draw it does. Render thread. */
public final class XrayFaults {
    private XrayFaults() {}

    /** Takes the buffers of {@code model} away behind its back. */
    public static void loseBuffers(XrayModel model) {
        model.heap().buffers().forEach(GpuBuffer::close);
    }
}
