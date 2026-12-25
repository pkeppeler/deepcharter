package io.github.pkeppeler.deepcharter.client.scanner.xray;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.DeviceInfo;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.nio.IntBuffer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryUtil;

/** Parts of one buffer that are drawn alike (#2292), in as few draw calls as the graphics card's driver takes. */
final class XrayDraws {
    private final IntArrayList firstCorners = new IntArrayList();
    private final IntArrayList counts = new IntArrayList();
    private int quads;

    void add(int firstCorner, int quads) {
        firstCorners.add(firstCorner);
        counts.add(6 * quads);
        this.quads += quads;
    }

    int quads() {
        return quads;
    }

    /** Draws them and answers the calls it took. Vulkan takes the numbers of a part side by side, OpenGL in lists. */
    int draw(RenderPass pass) {
        DeviceInfo device = RenderSystem.getDevice().getDeviceInfo();
        int parts = counts.size();
        if (device.features().multiDrawDirectInterleaved()) {
            int most = device.limits().maxMultiDrawDirectInterleavedDrawCount();
            IntBuffer numbers = MemoryUtil.memAllocInt(3 * parts);
            try {
                for (int i = 0; i < parts; i++) {
                    numbers.put(0).put(counts.getInt(i)).put(firstCorners.getInt(i));
                }
                int calls = 0;
                for (int from = 0; from < parts; from += most) {
                    int now = Math.min(most, parts - from);
                    pass.multiDrawIndexed(numbers.slice(3 * from, 3 * now), 1, 0, now);
                    calls++;
                }
                return calls;
            } finally {
                MemoryUtil.memFree(numbers);
            }
        }
        if (device.features().multiDrawDirectSeparate()) {
            PointerBuffer offsets = MemoryUtil.memCallocPointer(parts);
            IntBuffer indices =
                    MemoryUtil.memAllocInt(parts).put(counts.toIntArray()).flip();
            IntBuffer corners =
                    MemoryUtil.memAllocInt(parts).put(firstCorners.toIntArray()).flip();
            try {
                pass.multiDrawIndexed(offsets, indices, corners, parts);
                return 1;
            } finally {
                MemoryUtil.memFree(offsets);
                MemoryUtil.memFree(indices);
                MemoryUtil.memFree(corners);
            }
        }
        for (int i = 0; i < parts; i++) {
            pass.drawIndexed(counts.getInt(i), 1, 0, firstCorners.getInt(i), 0);
        }
        return parts;
    }
}
