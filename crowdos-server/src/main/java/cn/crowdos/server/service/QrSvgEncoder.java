/*
 * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package cn.crowdos.server.service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Zero-dependency offline ISO/IEC 18004 QR Code SVG generator supporting UTF-8 Byte mode,
 * Versions 1 through 10 (up to 271 UTF-8 bytes at ECC L / 213 bytes at ECC M), Reed-Solomon
 * error correction over GF(256), all 8 mask patterns with ISO penalty scoring, and crisp
 * merged-path XML {@code <svg>} output.
 */
public final class QrSvgEncoder {

    private static final int MIN_VERSION = 1;
    private static final int MAX_VERSION = 10;

    private static final int[][] ALIGNMENT_PATTERNS = new int[][]{
            {},
            {},
            {6, 18},
            {6, 22},
            {6, 26},
            {6, 30},
            {6, 34},
            {6, 22, 38},
            {6, 24, 42},
            {6, 26, 46},
            {6, 28, 50}
    };

    // [ecCodewordsPerBlock, group1Blocks, group1Data, group2Blocks, group2Data]
    private static final Map<String, int[][]> RS_BLOCK_TABLE = new HashMap<>();
    private static final Map<String, Integer> ECC_FORMAT_BITS = new HashMap<>();
    private static final int[] GF_EXP = new int[512];
    private static final int[] GF_LOG = new int[256];
    private static final Map<Integer, int[]> RS_GEN_CACHE = new HashMap<>();

    static {
        ECC_FORMAT_BITS.put("L", Integer.valueOf(1));
        ECC_FORMAT_BITS.put("M", Integer.valueOf(0));
        ECC_FORMAT_BITS.put("Q", Integer.valueOf(3));
        ECC_FORMAT_BITS.put("H", Integer.valueOf(2));

        RS_BLOCK_TABLE.put("L", new int[][]{
                null,
                {7, 1, 19, 0, 0},
                {10, 1, 34, 0, 0},
                {15, 1, 55, 0, 0},
                {20, 1, 80, 0, 0},
                {26, 1, 108, 0, 0},
                {18, 2, 68, 0, 0},
                {20, 2, 78, 0, 0},
                {24, 2, 97, 0, 0},
                {30, 2, 116, 0, 0},
                {18, 2, 68, 2, 69}
        });
        RS_BLOCK_TABLE.put("M", new int[][]{
                null,
                {10, 1, 16, 0, 0},
                {16, 1, 28, 0, 0},
                {26, 1, 44, 0, 0},
                {18, 2, 32, 0, 0},
                {24, 2, 43, 0, 0},
                {16, 4, 27, 0, 0},
                {18, 4, 31, 0, 0},
                {22, 2, 38, 2, 39},
                {22, 3, 36, 2, 37},
                {26, 4, 43, 1, 44}
        });
        RS_BLOCK_TABLE.put("Q", new int[][]{
                null,
                {13, 1, 13, 0, 0},
                {22, 1, 22, 0, 0},
                {18, 2, 17, 0, 0},
                {26, 2, 24, 0, 0},
                {18, 2, 15, 2, 16},
                {24, 4, 19, 0, 0},
                {18, 2, 14, 4, 15},
                {22, 4, 18, 2, 19},
                {20, 4, 16, 4, 17},
                {24, 6, 19, 2, 20}
        });
        RS_BLOCK_TABLE.put("H", new int[][]{
                null,
                {17, 1, 9, 0, 0},
                {28, 1, 16, 0, 0},
                {22, 2, 13, 0, 0},
                {16, 4, 9, 0, 0},
                {22, 2, 11, 2, 12},
                {28, 4, 15, 0, 0},
                {26, 4, 13, 1, 14},
                {26, 4, 14, 2, 15},
                {24, 4, 12, 4, 13},
                {28, 6, 15, 2, 16}
        });

        int x = 1;
        for (int i = 0; i < 255; i++) {
            GF_EXP[i] = x;
            GF_LOG[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) {
                x ^= 0x11d;
            }
        }
        for (int i = 255; i < 512; i++) {
            GF_EXP[i] = GF_EXP[i - 255];
        }
    }

    private QrSvgEncoder() {
    }

    /**
     * Encodes the provided text into a standalone XML {@code <svg>} QR code string.
     *
     * @param text     payload text to encode (must be non-blank and fit within QR v1..v10)
     * @param eccLevel error correction level ({@code L}, {@code M}, {@code Q}, or {@code H}; defaults to {@code M})
     * @param sizePx   optional pixel width/height attribute (clamped to {@code [64, 1024]})
     * @return standalone XML SVG markup
     */
    public static String encodeToSvg(String text, String eccLevel, int sizePx) {
        if (text == null || text.trim().isEmpty()) {
            throw new IllegalArgumentException("QR code text must not be null or blank");
        }
        String level = normalizeEccLevel(eccLevel);
        byte[] utf8Bytes = text.getBytes(StandardCharsets.UTF_8);
        int version = chooseVersion(utf8Bytes.length, level);
        int matrixSize = 17 + version * 4;

        int[] dataCodewords = buildDataCodewords(utf8Bytes, version, level);
        int[] allCodewords = buildInterleavedCodewords(dataCodewords, version, level);

        boolean[][] baseModules = new boolean[matrixSize][matrixSize];
        boolean[][] isFunction = new boolean[matrixSize][matrixSize];
        drawFunctionPatterns(baseModules, isFunction, version, level);
        placeCodewords(baseModules, isFunction, allCodewords);

        int bestPenalty = Integer.MAX_VALUE;
        boolean[][] bestModules = null;
        for (int mask = 0; mask < 8; mask++) {
            boolean[][] candidate = applyMask(baseModules, isFunction, mask, level);
            int score = evaluatePenalty(candidate);
            if (score < bestPenalty) {
                bestPenalty = score;
                bestModules = candidate;
            }
        }

        int margin = 4;
        int viewSize = matrixSize + margin * 2;
        int clampedSize = Math.max(64, Math.min(1024, sizePx > 0 ? sizePx : 220));
        StringBuilder path = new StringBuilder(matrixSize * matrixSize * 4);
        for (int r = 0; r < matrixSize; r++) {
            int c = 0;
            while (c < matrixSize) {
                if (!bestModules[r][c]) {
                    c++;
                    continue;
                }
                int startC = c;
                while (c < matrixSize && bestModules[r][c]) {
                    c++;
                }
                int runW = c - startC;
                path.append('M').append(startC + margin).append(',').append(r + margin)
                        .append('h').append(runW).append("v1h-").append(runW).append('z');
            }
        }

        return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 " + viewSize + " " + viewSize
                + "\" width=\"" + clampedSize + "\" height=\"" + clampedSize
                + "\" shape-rendering=\"crispEdges\" role=\"img\" aria-label=\"CrowdOS QR Code\">"
                + "<rect width=\"" + viewSize + "\" height=\"" + viewSize + "\" fill=\"#ffffff\"/>"
                + "<path d=\"" + path + "\" fill=\"#000000\"/>"
                + "</svg>";
    }

    private static String normalizeEccLevel(String eccLevel) {
        if (eccLevel == null || eccLevel.trim().isEmpty()) {
            return "M";
        }
        String key = eccLevel.trim().toUpperCase(Locale.ROOT);
        return ECC_FORMAT_BITS.containsKey(key) ? key : "M";
    }

    private static int getTotalDataCodewords(int version, String eccLevel) {
        int[] spec = RS_BLOCK_TABLE.get(eccLevel)[version];
        return spec[1] * spec[2] + spec[3] * spec[4];
    }

    private static int chooseVersion(int byteLength, String eccLevel) {
        for (int v = MIN_VERSION; v <= MAX_VERSION; v++) {
            int countBits = v <= 9 ? 8 : 16;
            int requiredBits = 4 + countBits + byteLength * 8;
            int capacityBits = getTotalDataCodewords(v, eccLevel) * 8;
            if (requiredBits <= capacityBits) {
                return v;
            }
        }
        throw new IllegalArgumentException(
                "QR payload too long (" + byteLength + " UTF-8 bytes) for QR Versions 1-10 at ECC " + eccLevel
        );
    }

    private static int gfMul(int a, int b) {
        if (a == 0 || b == 0) {
            return 0;
        }
        return GF_EXP[GF_LOG[a] + GF_LOG[b]];
    }

    private static synchronized int[] getRsGeneratorPoly(int degree) {
        int[] cached = RS_GEN_CACHE.get(Integer.valueOf(degree));
        if (cached != null) {
            return cached;
        }
        int[] poly = new int[]{1};
        for (int i = 0; i < degree; i++) {
            int[] next = new int[poly.length + 1];
            int rootVal = GF_EXP[i];
            for (int j = 0; j < poly.length; j++) {
                next[j] ^= poly[j];
                next[j + 1] ^= gfMul(poly[j], rootVal);
            }
            poly = next;
        }
        RS_GEN_CACHE.put(Integer.valueOf(degree), poly);
        return poly;
    }

    private static int[] computeRsEcc(int[] dataBytes, int offset, int length, int ecLen) {
        int[] gen = getRsGeneratorPoly(ecLen);
        int[] rem = new int[ecLen];
        for (int i = 0; i < length; i++) {
            int factor = dataBytes[offset + i] ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, ecLen - 1);
            rem[ecLen - 1] = 0;
            if (factor != 0) {
                for (int j = 0; j < ecLen; j++) {
                    rem[j] ^= gfMul(gen[j + 1], factor);
                }
            }
        }
        return rem;
    }

    private static void pushBits(List<Integer> bits, int value, int bitCount) {
        for (int i = bitCount - 1; i >= 0; i--) {
            bits.add(Integer.valueOf((value >>> i) & 1));
        }
    }

    private static int[] buildDataCodewords(byte[] utf8Bytes, int version, String eccLevel) {
        int totalDataCodewords = getTotalDataCodewords(version, eccLevel);
        int totalDataBits = totalDataCodewords * 8;
        int countBits = version <= 9 ? 8 : 16;
        List<Integer> bits = new ArrayList<>(totalDataBits);

        pushBits(bits, 0x4, 4);
        pushBits(bits, utf8Bytes.length, countBits);
        for (byte b : utf8Bytes) {
            pushBits(bits, b & 0xFF, 8);
        }
        int termLen = Math.min(4, totalDataBits - bits.size());
        for (int i = 0; i < termLen; i++) {
            bits.add(Integer.valueOf(0));
        }
        while ((bits.size() % 8) != 0) {
            bits.add(Integer.valueOf(0));
        }

        int[] codewords = new int[totalDataCodewords];
        int cwIdx = 0;
        for (int i = 0; i < bits.size(); i += 8) {
            int val = 0;
            for (int j = 0; j < 8; j++) {
                val = (val << 1) | bits.get(i + j).intValue();
            }
            codewords[cwIdx++] = val;
        }
        int padToggle = 0;
        while (cwIdx < totalDataCodewords) {
            codewords[cwIdx++] = (padToggle == 0) ? 0xEC : 0x11;
            padToggle ^= 1;
        }
        return codewords;
    }

    private static int[] buildInterleavedCodewords(int[] dataCodewords, int version, String eccLevel) {
        int[] spec = RS_BLOCK_TABLE.get(eccLevel)[version];
        int ecLen = spec[0];
        int g1Blocks = spec[1];
        int g1DataLen = spec[2];
        int g2Blocks = spec[3];
        int g2DataLen = spec[4];

        int totalBlocks = g1Blocks + g2Blocks;
        int[][] blockData = new int[totalBlocks][];
        int[][] blockEcc = new int[totalBlocks][];
        int offset = 0;
        int idx = 0;

        for (int i = 0; i < g1Blocks; i++) {
            int[] slice = new int[g1DataLen];
            System.arraycopy(dataCodewords, offset, slice, 0, g1DataLen);
            blockData[idx] = slice;
            blockEcc[idx] = computeRsEcc(dataCodewords, offset, g1DataLen, ecLen);
            offset += g1DataLen;
            idx++;
        }
        for (int i = 0; i < g2Blocks; i++) {
            int[] slice = new int[g2DataLen];
            System.arraycopy(dataCodewords, offset, slice, 0, g2DataLen);
            blockData[idx] = slice;
            blockEcc[idx] = computeRsEcc(dataCodewords, offset, g2DataLen, ecLen);
            offset += g2DataLen;
            idx++;
        }

        int maxDataLen = Math.max(g1DataLen, g2DataLen);
        int[] result = new int[dataCodewords.length + totalBlocks * ecLen];
        int outIdx = 0;
        for (int i = 0; i < maxDataLen; i++) {
            for (int b = 0; b < totalBlocks; b++) {
                if (i < blockData[b].length) {
                    result[outIdx++] = blockData[b][i];
                }
            }
        }
        for (int i = 0; i < ecLen; i++) {
            for (int b = 0; b < totalBlocks; b++) {
                result[outIdx++] = blockEcc[b][i];
            }
        }
        return result;
    }

    private static void setFunctionModule(boolean[][] modules, boolean[][] isFunction, int r, int c, boolean isDark) {
        modules[r][c] = isDark;
        isFunction[r][c] = true;
    }

    private static void drawFinderPattern(boolean[][] modules, boolean[][] isFunction, int topRow, int leftCol) {
        int size = modules.length;
        for (int dr = -1; dr <= 7; dr++) {
            int r = topRow + dr;
            if (r < 0 || r >= size) {
                continue;
            }
            for (int dc = -1; dc <= 7; dc++) {
                int c = leftCol + dc;
                if (c < 0 || c >= size) {
                    continue;
                }
                int dist = Math.max(Math.abs(dr - 3), Math.abs(dc - 3));
                setFunctionModule(modules, isFunction, r, c, dist != 2 && dist != 4);
            }
        }
    }

    private static void drawAlignmentPattern(boolean[][] modules, boolean[][] isFunction, int centerRow, int centerCol) {
        for (int dr = -2; dr <= 2; dr++) {
            for (int dc = -2; dc <= 2; dc++) {
                int dist = Math.max(Math.abs(dr), Math.abs(dc));
                setFunctionModule(modules, isFunction, centerRow + dr, centerCol + dc, dist != 1);
            }
        }
    }

    private static int computeFormatBits(String eccLevel, int maskPattern) {
        int data = (ECC_FORMAT_BITS.get(eccLevel).intValue() << 3) | (maskPattern & 0x7);
        int rem = data << 10;
        for (int i = 14; i >= 10; i--) {
            if (((rem >>> i) & 1) != 0) {
                rem ^= 0x537 << (i - 10);
            }
        }
        return ((data << 10) | rem) ^ 0x5412;
    }

    private static void drawFormatBits(boolean[][] modules, boolean[][] isFunction, String eccLevel, int maskPattern) {
        int size = modules.length;
        int bits = computeFormatBits(eccLevel, maskPattern);
        for (int i = 0; i <= 5; i++) {
            setFunctionModule(modules, isFunction, i, 8, ((bits >>> i) & 1) != 0);
        }
        setFunctionModule(modules, isFunction, 7, 8, ((bits >>> 6) & 1) != 0);
        setFunctionModule(modules, isFunction, 8, 8, ((bits >>> 7) & 1) != 0);
        setFunctionModule(modules, isFunction, 8, 7, ((bits >>> 8) & 1) != 0);
        for (int i = 9; i <= 14; i++) {
            setFunctionModule(modules, isFunction, 8, 14 - i, ((bits >>> i) & 1) != 0);
        }
        for (int i = 0; i <= 7; i++) {
            setFunctionModule(modules, isFunction, 8, size - 1 - i, ((bits >>> i) & 1) != 0);
        }
        for (int i = 8; i <= 14; i++) {
            setFunctionModule(modules, isFunction, size - 15 + i, 8, ((bits >>> i) & 1) != 0);
        }
        setFunctionModule(modules, isFunction, size - 8, 8, true);
    }

    private static int computeVersionBits(int version) {
        int rem = version << 12;
        for (int i = 17; i >= 12; i--) {
            if (((rem >>> i) & 1) != 0) {
                rem ^= 0x1F25 << (i - 12);
            }
        }
        return (version << 12) | rem;
    }

    private static void drawVersionBits(boolean[][] modules, boolean[][] isFunction, int version) {
        if (version < 7) {
            return;
        }
        int size = modules.length;
        int bits = computeVersionBits(version);
        for (int i = 0; i < 18; i++) {
            boolean isDark = ((bits >>> i) & 1) != 0;
            int a = size - 11 + (i % 3);
            int b = i / 3;
            setFunctionModule(modules, isFunction, a, b, isDark);
            setFunctionModule(modules, isFunction, b, a, isDark);
        }
    }

    private static void drawFunctionPatterns(boolean[][] modules, boolean[][] isFunction, int version, String eccLevel) {
        int size = modules.length;
        for (int i = 0; i < size; i++) {
            setFunctionModule(modules, isFunction, 6, i, (i % 2) == 0);
            setFunctionModule(modules, isFunction, i, 6, (i % 2) == 0);
        }
        drawFinderPattern(modules, isFunction, 0, 0);
        drawFinderPattern(modules, isFunction, 0, size - 7);
        drawFinderPattern(modules, isFunction, size - 7, 0);

        int[] alignCoords = ALIGNMENT_PATTERNS[version];
        int nAlign = alignCoords.length;
        for (int i = 0; i < nAlign; i++) {
            for (int j = 0; j < nAlign; j++) {
                if ((i == 0 && j == 0) || (i == 0 && j == nAlign - 1) || (i == nAlign - 1 && j == 0)) {
                    continue;
                }
                drawAlignmentPattern(modules, isFunction, alignCoords[i], alignCoords[j]);
            }
        }
        drawFormatBits(modules, isFunction, eccLevel, 0);
        drawVersionBits(modules, isFunction, version);
    }

    private static void placeCodewords(boolean[][] modules, boolean[][] isFunction, int[] allCodewords) {
        int size = modules.length;
        int totalBits = allCodewords.length * 8;
        int bitIdx = 0;
        boolean upward = true;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) {
                right = 5;
            }
            for (int step = 0; step < size; step++) {
                int r = upward ? (size - 1 - step) : step;
                for (int j = 0; j < 2; j++) {
                    int c = right - j;
                    if (!isFunction[r][c]) {
                        boolean bit = false;
                        if (bitIdx < totalBits) {
                            bit = ((allCodewords[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) != 0;
                        }
                        modules[r][c] = bit;
                        bitIdx++;
                    }
                }
            }
            upward = !upward;
        }
    }

    private static boolean shouldInvertMask(int maskPattern, int r, int c) {
        switch (maskPattern) {
            case 0:
                return ((r + c) % 2) == 0;
            case 1:
                return (r % 2) == 0;
            case 2:
                return (c % 3) == 0;
            case 3:
                return ((r + c) % 3) == 0;
            case 4:
                return (((r / 2) + (c / 3)) % 2) == 0;
            case 5:
                return ((r * c) % 2) + ((r * c) % 3) == 0;
            case 6:
                return ((((r * c) % 2) + ((r * c) % 3)) % 2) == 0;
            case 7:
                return ((((r + c) % 2) + ((r * c) % 3)) % 2) == 0;
            default:
                return false;
        }
    }

    private static boolean[][] applyMask(boolean[][] baseModules, boolean[][] isFunction, int maskPattern, String eccLevel) {
        int size = baseModules.length;
        boolean[][] masked = new boolean[size][size];
        for (int r = 0; r < size; r++) {
            System.arraycopy(baseModules[r], 0, masked[r], 0, size);
            for (int c = 0; c < size; c++) {
                if (!isFunction[r][c] && shouldInvertMask(maskPattern, r, c)) {
                    masked[r][c] = !masked[r][c];
                }
            }
        }
        drawFormatBits(masked, isFunction, eccLevel, maskPattern);
        return masked;
    }

    private static boolean hasFinderLikePattern(boolean[] line, int s) {
        boolean p1 = line[s] && !line[s + 1] && line[s + 2] && line[s + 3] && line[s + 4]
                && !line[s + 5] && line[s + 6] && !line[s + 7] && !line[s + 8] && !line[s + 9] && !line[s + 10];
        if (p1) {
            return true;
        }
        return !line[s] && !line[s + 1] && !line[s + 2] && !line[s + 3] && line[s + 4]
                && !line[s + 5] && line[s + 6] && line[s + 7] && line[s + 8] && !line[s + 9] && line[s + 10];
    }

    private static int evaluatePenalty(boolean[][] modules) {
        int size = modules.length;
        int penalty = 0;

        for (int r = 0; r < size; r++) {
            boolean[] row = modules[r];
            boolean runColor = row[0];
            int runLen = 1;
            for (int c = 1; c < size; c++) {
                if (row[c] == runColor) {
                    runLen++;
                } else {
                    if (runLen >= 5) {
                        penalty += 3 + (runLen - 5);
                    }
                    runColor = row[c];
                    runLen = 1;
                }
            }
            if (runLen >= 5) {
                penalty += 3 + (runLen - 5);
            }
            for (int c = 0; c <= size - 11; c++) {
                if (hasFinderLikePattern(row, c)) {
                    penalty += 40;
                }
            }
        }

        boolean[] colBuf = new boolean[size];
        for (int c = 0; c < size; c++) {
            for (int r = 0; r < size; r++) {
                colBuf[r] = modules[r][c];
            }
            boolean runColor = colBuf[0];
            int runLen = 1;
            for (int r = 1; r < size; r++) {
                if (colBuf[r] == runColor) {
                    runLen++;
                } else {
                    if (runLen >= 5) {
                        penalty += 3 + (runLen - 5);
                    }
                    runColor = colBuf[r];
                    runLen = 1;
                }
            }
            if (runLen >= 5) {
                penalty += 3 + (runLen - 5);
            }
            for (int r = 0; r <= size - 11; r++) {
                if (hasFinderLikePattern(colBuf, r)) {
                    penalty += 40;
                }
            }
        }

        for (int r = 0; r < size - 1; r++) {
            for (int c = 0; c < size - 1; c++) {
                boolean color = modules[r][c];
                if (color == modules[r][c + 1]
                        && color == modules[r + 1][c]
                        && color == modules[r + 1][c + 1]) {
                    penalty += 3;
                }
            }
        }

        int darkCount = 0;
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                if (modules[r][c]) {
                    darkCount++;
                }
            }
        }
        int total = size * size;
        int k = Math.abs(darkCount * 20 - total * 10) / total;
        penalty += k * 10;
        return penalty;
    }
}
