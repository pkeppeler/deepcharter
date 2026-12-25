package io.github.pkeppeler.deepcharter.client.scanner.xray;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.TlsfAllocator;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * The buffers on the graphics card that every region of the 3D view (#2292) lies in, so that one draw call takes all
 * the regions of a buffer. The game keeps its terrain the same way. Render thread.
 */
final class XrayHeap implements AutoCloseable {
    private static final int BYTES = 16 * 1024 * 1024;

    private final List<Block> blocks = new ArrayList<>();

    /** One buffer, and who has what of it. */
    private static final class Block extends TlsfAllocator.Heap {
        private final GpuBuffer buffer;
        private final TlsfAllocator allocator;

        Block(long size) {
            super(size);
            buffer = RenderSystem.getDevice()
                    .createBuffer(() -> "deepcharter x-ray", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, size);
            allocator = new TlsfAllocator(this);
        }
    }

    /** A place in one of the buffers. */
    record Place(Block block, TlsfAllocator.Allocation allocation) {
        GpuBuffer buffer() {
            return block.buffer;
        }

        long offset() {
            return allocation.getOffsetFromHeap();
        }

        void free() {
            block.allocator.free(allocation);
        }
    }

    /** Puts {@code bytes} on the graphics card, at a multiple of {@link XrayRegion#QUAD_BYTES}. */
    Place put(ByteBuffer bytes) {
        Place place = place(bytes.remaining());
        RenderSystem.getDevice()
                .createCommandEncoder()
                .writeToBuffer(place.buffer().slice(place.offset(), bytes.remaining()), bytes);
        return place;
    }

    private Place place(int size) {
        for (Block block : blocks) {
            TlsfAllocator.Allocation allocation = block.allocator.allocate(size, XrayRegion.QUAD_BYTES);
            if (allocation != null) {
                return new Place(block, allocation);
            }
        }
        // Room for the allocator to round up in, for a region larger than a whole buffer.
        Block block = new Block(Math.max(BYTES, 2L * size));
        blocks.add(block);
        TlsfAllocator.Allocation allocation = block.allocator.allocate(size, XrayRegion.QUAD_BYTES);
        if (allocation == null) {
            throw new IllegalStateException("an empty buffer has no room for " + size + " bytes");
        }
        return new Place(block, allocation);
    }

    /** The buffers in use, each drawn on its own. */
    List<GpuBuffer> buffers() {
        return blocks.stream().map(block -> block.buffer).toList();
    }

    long bytes() {
        return blocks.stream().mapToLong(block -> block.buffer.size()).sum();
    }

    @Override
    public void close() {
        blocks.forEach(block -> block.buffer.close());
        blocks.clear();
    }
}
