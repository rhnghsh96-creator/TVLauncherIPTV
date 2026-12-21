package com.gathin.tvhome;

/**
 * A QR code made on the stick, so a phone can read a list off the TV. Text is stored as bytes at the lowest
 * error-correction level, in the smallest version (size) that holds it. Follows the published standard
 * (ISO/IEC 18004); nothing here needs the network.
 */
final class Qr {

    /** Modules along one side, and the modules themselves: true is dark. Indexed [y][x]. */
    final int size, version;
    final boolean[][] dark;
    private final boolean[][] fixed;        // modules that are part of the pattern, not data

    private static final int[] ECC_PER_BLOCK = {-1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30,
            28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30};
    private static final int[] BLOCKS = {-1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12,
            12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25};

    /** The most bytes a code of `version` holds. */
    static int capacity(int version) {
        return dataCodewords(version) - (version <= 9 ? 2 : 3);
    }

    /** A code holding `data`, or null if it is too long for any size. `mask` 0 to 7, or -1 for the best one. */
    static Qr encode(byte[] data, int mask) {
        int v = 1;
        while (v <= 40 && capacity(v) < data.length) v++;
        return v > 40 ? null : new Qr(v, data, mask);
    }

    private Qr(int version, byte[] data, int mask) {
        this.version = version;
        size = version * 4 + 17;
        dark = new boolean[size][size];
        fixed = new boolean[size][size];
        drawPatterns();
        byte[] all = withCorrection(codewords(data));
        drawCodewords(all);
        if (mask < 0) {
            int best = Integer.MAX_VALUE;
            for (int i = 0; i < 8; i++) {
                applyMask(i);
                drawFormat(i);
                int penalty = penalty();
                if (penalty < best) {
                    best = penalty;
                    mask = i;
                }
                applyMask(i);       // the same mask again undoes it
            }
        }
        applyMask(mask);
        drawFormat(mask);
    }

    // ---- data --------------------------------------------------------------------------------------

    private static int rawModules(int ver) {
        int result = (16 * ver + 128) * ver + 64;
        if (ver >= 2) {
            int align = ver / 7 + 2;
            result -= (25 * align - 10) * align - 55;
            if (ver >= 7) result -= 36;
        }
        return result;
    }

    private static int dataCodewords(int ver) {
        return rawModules(ver) / 8 - ECC_PER_BLOCK[ver] * BLOCKS[ver];
    }

    /** The data as codewords: byte mode, the length, the bytes, then padding to the code's capacity. */
    private byte[] codewords(byte[] data) {
        int total = dataCodewords(version);
        byte[] out = new byte[total];
        int[] at = {0};
        put(out, at, 4, 4);
        put(out, at, data.length, version <= 9 ? 8 : 16);
        for (byte b : data) put(out, at, b & 0xFF, 8);
        put(out, at, 0, Math.min(4, total * 8 - at[0]));
        at[0] = (at[0] + 7) / 8 * 8;
        for (int pad = 0xEC; at[0] < total * 8; pad ^= 0xEC ^ 0x11) put(out, at, pad, 8);
        return out;
    }

    private static void put(byte[] out, int[] at, int value, int bits) {
        for (int i = bits - 1; i >= 0; i--, at[0]++) {
            if (((value >>> i) & 1) != 0) out[at[0] >>> 3] |= (byte) (0x80 >>> (at[0] & 7));
        }
    }

    /** Splits the data into blocks, adds each block's error-correction bytes, and interleaves them. */
    private byte[] withCorrection(byte[] data) {
        int blocks = BLOCKS[version], eccLen = ECC_PER_BLOCK[version], raw = rawModules(version) / 8;
        int shortBlocks = blocks - raw % blocks, shortLen = raw / blocks;
        byte[][] all = new byte[blocks][];
        byte[] divisor = rsDivisor(eccLen);
        for (int i = 0, k = 0; i < blocks; i++) {
            int len = shortLen - eccLen + (i < shortBlocks ? 0 : 1);
            byte[] part = java.util.Arrays.copyOfRange(data, k, k + len);
            k += len;
            byte[] block = java.util.Arrays.copyOf(part, shortLen + 1);
            byte[] ecc = rsRemainder(part, divisor);
            System.arraycopy(ecc, 0, block, block.length - eccLen, ecc.length);
            all[i] = block;
        }
        byte[] out = new byte[raw];
        for (int i = 0, k = 0; i < all[0].length; i++) {
            for (int j = 0; j < all.length; j++) {
                if (i != shortLen - eccLen || j >= shortBlocks) out[k++] = all[j][i];
            }
        }
        return out;
    }

    private static byte[] rsDivisor(int degree) {
        byte[] result = new byte[degree];
        result[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < result.length; j++) {
                result[j] = (byte) mul(result[j] & 0xFF, root);
                if (j + 1 < result.length) result[j] ^= result[j + 1];
            }
            root = mul(root, 2);
        }
        return result;
    }

    private static byte[] rsRemainder(byte[] data, byte[] divisor) {
        byte[] result = new byte[divisor.length];
        for (byte b : data) {
            int factor = (b ^ result[0]) & 0xFF;
            System.arraycopy(result, 1, result, 0, result.length - 1);
            result[result.length - 1] = 0;
            for (int i = 0; i < result.length; i++) result[i] ^= (byte) mul(divisor[i] & 0xFF, factor);
        }
        return result;
    }

    private static int mul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z & 0xFF;
    }

    // ---- drawing -----------------------------------------------------------------------------------

    private void fix(int x, int y, boolean on) {
        dark[y][x] = on;
        fixed[y][x] = true;
    }

    private void drawPatterns() {
        for (int i = 0; i < size; i++) {
            fix(6, i, i % 2 == 0);
            fix(i, 6, i % 2 == 0);
        }
        int[][] corners = {{3, 3}, {size - 4, 3}, {3, size - 4}};
        for (int[] c : corners) {
            for (int dy = -4; dy <= 4; dy++) {
                for (int dx = -4; dx <= 4; dx++) {
                    int dist = Math.max(Math.abs(dx), Math.abs(dy)), x = c[0] + dx, y = c[1] + dy;
                    if (x >= 0 && x < size && y >= 0 && y < size) fix(x, y, dist != 2 && dist != 4);
                }
            }
        }
        int[] align = alignment();
        for (int i = 0; i < align.length; i++) {
            for (int j = 0; j < align.length; j++) {
                if ((i == 0 && j == 0) || (i == 0 && j == align.length - 1) || (i == align.length - 1 && j == 0)) continue;
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -2; dx <= 2; dx++) fix(align[i] + dx, align[j] + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
                }
            }
        }
        drawFormat(0);
        if (version >= 7) {
            int rem = version;
            for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
            int bits = version << 12 | rem;
            for (int i = 0; i < 18; i++) {
                boolean bit = ((bits >>> i) & 1) != 0;
                int a = size - 11 + i % 3, b = i / 3;
                fix(a, b, bit);
                fix(b, a, bit);
            }
        }
    }

    private int[] alignment() {
        if (version == 1) return new int[0];
        int n = version / 7 + 2;
        int step = version == 32 ? 26 : (version * 4 + n * 2 + 1) / (n * 2 - 2) * 2;
        int[] result = new int[n];
        result[0] = 6;
        for (int i = n - 1, pos = size - 7; i >= 1; i--, pos -= step) result[i] = pos;
        return result;
    }

    private void drawFormat(int mask) {
        int data = 1 << 3 | mask;           // 1 is the lowest error-correction level
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = (data << 10 | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) fix(8, i, bit(bits, i));
        fix(8, 7, bit(bits, 6));
        fix(8, 8, bit(bits, 7));
        fix(7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) fix(14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) fix(size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) fix(8, size - 15 + i, bit(bits, i));
        fix(8, size - 8, true);
    }

    private static boolean bit(int x, int i) {
        return ((x >>> i) & 1) != 0;
    }

    private void drawCodewords(byte[] data) {
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean upward = ((right + 1) & 2) == 0;
                    int y = upward ? size - 1 - vert : vert;
                    if (!fixed[y][x] && i < data.length * 8) {
                        dark[y][x] = bit(data[i >>> 3], 7 - (i & 7));
                        i++;
                    }
                }
            }
        }
    }

    private void applyMask(int mask) {
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                boolean invert;
                switch (mask) {
                    case 0: invert = (x + y) % 2 == 0; break;
                    case 1: invert = y % 2 == 0; break;
                    case 2: invert = x % 3 == 0; break;
                    case 3: invert = (x + y) % 3 == 0; break;
                    case 4: invert = (x / 3 + y / 2) % 2 == 0; break;
                    case 5: invert = x * y % 2 + x * y % 3 == 0; break;
                    case 6: invert = (x * y % 2 + x * y % 3) % 2 == 0; break;
                    default: invert = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
                }
                dark[y][x] ^= invert & !fixed[y][x];
            }
        }
    }

    /** How hard this pattern is for a camera to read: long runs, solid squares, finder look-alikes, imbalance. */
    private int penalty() {
        int result = 0, darkCount = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int a = 0; a < size; a++) {
                int run = 0, history = 0;
                boolean colour = false;
                for (int b = 0; b < size; b++) {
                    boolean m = pass == 0 ? dark[a][b] : dark[b][a];
                    if (b > 0 && m == colour) {
                        run++;
                        if (run == 5) result += 3;
                        else if (run > 5) result++;
                    } else {
                        colour = m;
                        run = 1;
                    }
                    history = ((history << 1) | (m ? 1 : 0)) & 0x7FF;
                    if (b >= 10 && (history == 0x5D0 || history == 0x05D)) result += 40;
                }
            }
        }
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (dark[y][x]) darkCount++;
                if (x < size - 1 && y < size - 1 && dark[y][x] == dark[y][x + 1] && dark[y][x] == dark[y + 1][x]
                        && dark[y][x] == dark[y + 1][x + 1]) result += 3;
            }
        }
        int total = size * size;
        result += (Math.abs(darkCount * 20 - total * 10) + total - 1) / total * 10;
        return result;
    }
}
