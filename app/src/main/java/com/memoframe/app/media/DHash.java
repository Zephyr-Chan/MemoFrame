package com.memoframe.app.media;

/** 比较相邻像素的亮度生成差异指纹，供相似照片筛选。 */
public final class DHash {
    /** 本类只提供静态入口，隐藏构造方法以免调用方创建多余实例。 */
    private DHash() {}

    /** 比较缩小图像中相邻采样点的亮度，按比较结果逐位构建照片指纹。 */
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

    /** 先异或两张照片的指纹，再数不同的位数，距离越小表示亮度结构越接近。 */
    public static int distance(long left, long right) {
        return Long.bitCount(left ^ right);
    }

    /** 用颜色通道计算灰度值。 */
    public static int gray(int argb) {
        return ((argb >> 16 & 255) * 299 + (argb >> 8 & 255) * 587 + (argb & 255) * 114) / 1000;
    }

    /** 遍历像素累计亮度和相邻差异，根据这些信息计算同组照片的比较分值。 */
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
