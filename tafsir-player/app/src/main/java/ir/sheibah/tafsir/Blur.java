package ir.sheibah.tafsir;

/** Box blur over ARGB pixels; three passes look like a Gaussian. Pure Java, testable off-device. */
final class Blur {
    static void apply(int[] px, int[] tmp, int w, int h, int radius) {
        for (int i = 0; i < 3; i++) {
            pass(px, tmp, w, h, radius, 1, w);   // rows
            pass(tmp, px, h, w, radius, w, 1);   // columns
        }
    }

    /** Averages along lines of length n; "step" moves along a line, "next" moves to the next line. */
    private static void pass(int[] from, int[] to, int n, int lines, int r, int step, int next) {
        int size = 2 * r + 1;
        for (int line = 0; line < lines; line++) {
            int base = line * next;
            int red = 0, green = 0, blue = 0;
            for (int i = -r; i <= r; i++) {
                int p = from[base + Math.max(0, Math.min(n - 1, i)) * step];
                red += p >> 16 & 255;
                green += p >> 8 & 255;
                blue += p & 255;
            }
            for (int i = 0; i < n; i++) {
                to[base + i * step] = 0xFF000000 | red / size << 16 | green / size << 8 | blue / size;
                int out = from[base + Math.max(0, i - r) * step];
                int in = from[base + Math.min(n - 1, i + r + 1) * step];
                red += (in >> 16 & 255) - (out >> 16 & 255);
                green += (in >> 8 & 255) - (out >> 8 & 255);
                blue += (in & 255) - (out & 255);
            }
        }
    }
}
