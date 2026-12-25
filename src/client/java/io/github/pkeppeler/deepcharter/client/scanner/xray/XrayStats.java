package io.github.pkeppeler.deepcharter.client.scanner.xray;

import java.util.Locale;

/**
 * What the 3D view costs (#2292), for a player to read on their own machine: F3 shows it in the view, and it is logged
 * when the view closes. Render thread.
 */
public final class XrayStats {
    private static final double MILLI = 1e6;

    private int frames;
    private int drawn;
    private long lastFrame;
    private long frameNanos;
    private long longestFrame;
    private long cpuNanos;
    private long gpuNanos;
    private Load load = new Load(0, 0, 0);

    /** One drawing of the view: its triangles, its draw calls, and what the model holds on the graphics card. */
    public record Load(int triangles, int draws, long bytes) {}

    /** A frame with the view in it, drawn again or not. */
    void frame() {
        long now = System.nanoTime();
        if (frames++ > 0) {
            frameNanos += now - lastFrame;
            longestFrame = Math.max(longestFrame, now - lastFrame);
        }
        lastFrame = now;
    }

    void drawn(long nanos, Load now) {
        drawn++;
        cpuNanos += nanos;
        load = now;
    }

    /** The graphics card's time for one drawing, once it is known. */
    void gpu(long nanos) {
        gpuNanos = nanos;
    }

    // test-seam: the client tests hold the triangles and draw calls, as a cloud container's times say nothing
    public Load load() {
        return load;
    }

    /** Frames with the view in them, and how many of those it was drawn anew in. */
    public int[] frames() {
        return new int[] {frames, drawn};
    }

    public String line() {
        return String.format(
                Locale.ROOT,
                "x-ray: %d frames, %.1f ms a frame, longest %.1f; drawn %d times, %.2f ms each, gpu %.2f ms;"
                        + " %d triangles in %d draws, %.1f MB",
                frames,
                frameNanos / MILLI / Math.max(1, frames - 1),
                longestFrame / MILLI,
                drawn,
                cpuNanos / MILLI / Math.max(1, drawn),
                gpuNanos / MILLI,
                load.triangles(),
                load.draws(),
                load.bytes() / 1e6);
    }
}
