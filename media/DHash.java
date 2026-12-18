package com.memoframe.app.media;

public final class DHash {
    private DHash() {}

    public static long fingerprint(int[] gray) {
        long hash = 0;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int index = y * 9 + x;
                hash = (hash << 1) | (gray[index] > gray[index + 1] ? 1 : 0);
            }
        }
        return hash;
    }

    public static int distance(long left, long right) {
        return Long.bitCount(left ^ right);
    }

    public static int gray(int argb) {
        return ((argb >> 16 & 255) * 299 + (argb >> 8 & 255) * 587 + (argb & 255) * 114) / 1000;
    }

    public static double quality(int[] pixels, int width, int height) {
        long brightness = 0;
        double energy = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int at = y * width + x;
                int center = gray(pixels[at]);
                brightness += center;
                if (x == 0 || y == 0 || x == width - 1 || y == height - 1) continue;
                int laplacian = 4 * center - gray(pixels[at - 1]) - gray(pixels[at + 1])
                        - gray(pixels[at - width]) - gray(pixels[at + width]);
                energy += laplacian * laplacian;
            }
        }
        double sharp = Math.min(1, Math.sqrt(energy / pixels.length) / 48.0);
        double exposure = 1 - Math.abs(2.0 * brightness / (pixels.length * 255.0) - 1);
        return 0.65 * sharp + 0.35 * exposure;
    }
}
