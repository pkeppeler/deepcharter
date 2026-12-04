package io.github.pkeppeler.deepcharter.test.support;

/**
 * Colour arithmetic for the theme tests: WCAG 2 contrast and the CIE76 distance in Lab, both on opaque ARGB with the
 * alpha ignored. The sRGB and Lab constants are the standard ones (D65 white).
 */
public final class Colours {
    private Colours() {}

    /**
     * A red-green colour deficiency at full severity, as Machado, Oliveira and Fernandes (2009) model it: a matrix on
     * linear RGB.
     */
    public enum Deficiency {
        DEUTERANOPE(new double[][] {
            {0.367322, 0.860646, -0.227968}, {0.280085, 0.672501, 0.047413}, {-0.011820, 0.042940, 0.968881}
        }),
        PROTANOPE(new double[][] {
            {0.152286, 1.052583, -0.204868}, {0.114503, 0.786281, 0.099216}, {-0.003882, -0.048116, 1.051998}
        });

        private final double[][] matrix;

        Deficiency(double[][] matrix) {
            this.matrix = matrix;
        }

        /** How {@code argb} looks to this eye, as opaque ARGB. */
        public int simulate(int argb) {
            double[] c = linear(argb, 1.0);
            int out = 0xFF000000;
            for (int i = 0; i < 3; i++) {
                double v = matrix[i][0] * c[0] + matrix[i][1] * c[1] + matrix[i][2] * c[2];
                v = Math.max(0, Math.min(1, v));
                double s = v <= 0.0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
                out |= (int) Math.round(s * 255) << (16 - 8 * i);
            }
            return out;
        }
    }

    /** The WCAG 2 contrast ratio of {@code a} against {@code b}, from 1 to 21. */
    public static double contrast(int a, int b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    /**
     * The CIE76 distance between {@code a} and {@code b}, each first dimmed to {@code light} of its linear light (1 is
     * as painted), as two pods look side by side in that light.
     */
    public static double deltaE(int a, int b, double light) {
        double[] la = lab(a, light);
        double[] lb = lab(b, light);
        return Math.sqrt(Math.pow(la[0] - lb[0], 2) + Math.pow(la[1] - lb[1], 2) + Math.pow(la[2] - lb[2], 2));
    }

    private static double luminance(int argb) {
        double[] c = linear(argb, 1.0);
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    private static double[] linear(int argb, double light) {
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = ((argb >> (16 - 8 * i)) & 0xFF) / 255.0;
            c[i] = light * (v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
        }
        return c;
    }

    private static double[] lab(int argb, double light) {
        double[] c = linear(argb, light);
        double x = (0.4124 * c[0] + 0.3576 * c[1] + 0.1805 * c[2]) / 0.95047;
        double y = 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
        double z = (0.0193 * c[0] + 0.1192 * c[1] + 0.9505 * c[2]) / 1.08883;
        double fx = f(x);
        double fy = f(y);
        double fz = f(z);
        return new double[] {116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz)};
    }

    private static double f(double t) {
        return t > 0.008856 ? Math.cbrt(t) : 7.787 * t + 16.0 / 116;
    }
}
