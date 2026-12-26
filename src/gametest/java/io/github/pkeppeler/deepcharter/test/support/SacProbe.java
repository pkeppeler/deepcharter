package io.github.pkeppeler.deepcharter.test.support;

import org.joml.Vector3f;

/**
 * What the client last did for the spore sacs in view (#1205): the specks they breathed out, whether their torn skin
 * was drawn, and how their loop had moved them. Render thread only. Test code only.
 */
public final class SacProbe {
    private static int specks;
    /** Specks made in the frame now drawn, and the most in any frame. */
    private static int inFrame;

    private static int most;
    private static boolean tornWhileWhole;
    private static boolean tornInBurst;
    private static Vector3f body = new Vector3f();
    private static Vector3f gills = new Vector3f();

    private SacProbe() {}

    public static void speck() {
        specks++;
        most = Math.max(most, ++inFrame);
    }

    /** A sac was posed: whether its torn skin is drawn, how far it is into its burst, and the size of two bones. */
    public static void posed(boolean torn, float burst, Vector3f bodySize, Vector3f gillsSize) {
        inFrame = 0;
        tornWhileWhole |= torn && burst == 0f;
        tornInBurst |= torn && burst > 0f;
        body = bodySize;
        gills = gillsSize;
    }

    public static int specks() {
        return specks;
    }

    /** The most specks made in one frame since the last call. */
    public static int takeMost() {
        int was = most;
        most = 0;
        return was;
    }

    public static boolean tornWhileWhole() {
        return tornWhileWhole;
    }

    public static boolean tornInBurst() {
        return tornInBurst;
    }

    /** The size of the body and of the gills in the last frame, as one row of numbers. */
    public static float[] pose() {
        return new float[] {body.x, body.y, body.z, gills.x, gills.y, gills.z};
    }
}
