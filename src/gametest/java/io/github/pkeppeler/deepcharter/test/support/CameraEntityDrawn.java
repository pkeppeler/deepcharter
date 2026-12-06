package io.github.pkeppeler.deepcharter.test.support;

import org.jspecify.annotations.Nullable;

/**
 * Whether the level drew the camera's own entity on the last frame, as the level extractor decided it: the frame's
 * entity list is cleared before a test can read it, so {@code test/mixin/CameraEntityDrawnMixin} notes the answer at
 * the end of each extraction while armed. Inert until {@link #arm}, ended by {@link #disarm} in a {@code finally}.
 * {@code TugChaseViewClientTest} reads it (#1972). Test code only.
 */
public final class CameraEntityDrawn {
    private static volatile boolean armed;
    private static volatile @Nullable Boolean drawn;

    private CameraEntityDrawn() {}

    public static void arm() {
        drawn = null;
        armed = true;
    }

    public static void disarm() {
        armed = false;
        drawn = null;
    }

    public static boolean armed() {
        return armed;
    }

    /** Noted by the mixin at the end of each frame's extraction. */
    public static void note(boolean cameraEntityDrawn) {
        drawn = cameraEntityDrawn;
    }

    /** The answer on the last frame extracted since {@link #arm}, null before the first. */
    public static @Nullable Boolean lastFrame() {
        return drawn;
    }
}
