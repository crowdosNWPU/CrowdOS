'use strict';

/**
 * CrowdOS 2.0 — Offline ISO/IEC 18004 QR Code Generator (Zero Dependency, Vanilla ES6)
 *
 * Supports:
 * - UTF-8 Byte mode (mode indicator 0100)
 * - QR Versions 1 through 10 (21x21 up to 57x57, up to 271 UTF-8 bytes at ECC L / 213 bytes at ECC M)
 * - GF(256) polynomial arithmetic (primitive polynomial 0x11D) and Reed-Solomon ECC (L, M, Q, H)
 * - Finder patterns + separators, alignment patterns (v >= 2), timing patterns, dark module
 * - BCH(15, 5) format info with XOR mask 0x5412 & BCH(18, 6) version info (v >= 7)
 * - All 8 ISO/IEC 18004 data mask patterns with 4-rule penalty scoring
 * - Crisp, standalone XML <svg> renderer with 4-module quiet zone and merged horizontal path runs
 */
(function (root) {
    const ECC_FORMAT_BITS = {
        L: 1, // 01
        M: 0, // 00
        Q: 3, // 11
        H: 2  // 10
    };

    // ISO/IEC 18004 Table E.1 — Alignment pattern center coordinates (versions 1..10)
    const ALIGNMENT_PATTERNS = [
        [],
        [],
        [6, 18],
        [6, 22],
        [6, 26],
        [6, 30],
        [6, 34],
        [6, 22, 38],
        [6, 24, 42],
        [6, 26, 46],
        [6, 28, 50]
    ];

    // ISO/IEC 18004 Table 9 — [ecCodewordsPerBlock, group1Blocks, group1Data, group2Blocks, group2Data]
    const RS_BLOCK_TABLE = {
        L: [
            null,
            [7, 1, 19, 0, 0],
            [10, 1, 34, 0, 0],
            [15, 1, 55, 0, 0],
            [20, 1, 80, 0, 0],
            [26, 1, 108, 0, 0],
            [18, 2, 68, 0, 0],
            [20, 2, 78, 0, 0],
            [24, 2, 97, 0, 0],
            [30, 2, 116, 0, 0],
            [18, 2, 68, 2, 69]
        ],
        M: [
            null,
            [10, 1, 16, 0, 0],
            [16, 1, 28, 0, 0],
            [26, 1, 44, 0, 0],
            [18, 2, 32, 0, 0],
            [24, 2, 43, 0, 0],
            [16, 4, 27, 0, 0],
            [18, 4, 31, 0, 0],
            [22, 2, 38, 2, 39],
            [22, 3, 36, 2, 37],
            [26, 4, 43, 1, 44]
        ],
        Q: [
            null,
            [13, 1, 13, 0, 0],
            [22, 1, 22, 0, 0],
            [18, 2, 17, 0, 0],
            [26, 2, 24, 0, 0],
            [18, 2, 15, 2, 16],
            [24, 4, 19, 0, 0],
            [18, 2, 14, 4, 15],
            [22, 4, 18, 2, 19],
            [20, 4, 16, 4, 17],
            [24, 6, 19, 2, 20]
        ],
        H: [
            null,
            [17, 1, 9, 0, 0],
            [28, 1, 16, 0, 0],
            [22, 2, 13, 0, 0],
            [16, 4, 9, 0, 0],
            [22, 2, 11, 2, 12],
            [28, 4, 15, 0, 0],
            [26, 4, 13, 1, 14],
            [26, 4, 14, 2, 15],
            [24, 4, 12, 4, 13],
            [28, 6, 15, 2, 16]
        ]
    };

    const MIN_VERSION = 1;
    const MAX_VERSION = 10;

    // Precompute GF(256) exp/log lookup tables using primitive polynomial 0x11D
    const GF_EXP = new Uint8Array(512);
    const GF_LOG = new Uint8Array(256);
    (function initGaloisTables() {
        let x = 1;
        for (let i = 0; i < 255; i++) {
            GF_EXP[i] = x;
            GF_LOG[x] = i;
            x <<= 1;
            if (x & 0x100) {
                x ^= 0x11d;
            }
        }
        for (let i = 255; i < 512; i++) {
            GF_EXP[i] = GF_EXP[i - 255];
        }
    })();

    function gfMul(a, b) {
        if (a === 0 || b === 0) {
            return 0;
        }
        return GF_EXP[GF_LOG[a] + GF_LOG[b]];
    }

    const RS_GEN_CACHE = new Map();

    function getRsGeneratorPoly(degree) {
        if (RS_GEN_CACHE.has(degree)) {
            return RS_GEN_CACHE.get(degree);
        }
        let poly = new Uint8Array([1]);
        for (let i = 0; i < degree; i++) {
            const next = new Uint8Array(poly.length + 1);
            const rootVal = GF_EXP[i];
            for (let j = 0; j < poly.length; j++) {
                next[j] ^= poly[j];
                next[j + 1] ^= gfMul(poly[j], rootVal);
            }
            poly = next;
        }
        RS_GEN_CACHE.set(degree, poly);
        return poly;
    }

    function computeRsEcc(dataBytes, ecLen) {
        const gen = getRsGeneratorPoly(ecLen);
        const rem = new Uint8Array(ecLen);
        for (let i = 0; i < dataBytes.length; i++) {
            const factor = dataBytes[i] ^ rem[0];
            for (let j = 0; j < ecLen - 1; j++) {
                rem[j] = rem[j + 1];
            }
            rem[ecLen - 1] = 0;
            if (factor !== 0) {
                for (let j = 0; j < ecLen; j++) {
                    rem[j] ^= gfMul(gen[j + 1], factor);
                }
            }
        }
        return rem;
    }

    function encodeUtf8(str) {
        const text = str === null || str === undefined ? '' : String(str);
        if (typeof TextEncoder !== 'undefined') {
            return new TextEncoder().encode(text);
        }
        const out = [];
        for (let i = 0; i < text.length; i++) {
            let code = text.charCodeAt(i);
            if (code >= 0xd800 && code <= 0xdbff && i + 1 < text.length) {
                const next = text.charCodeAt(i + 1);
                if (next >= 0xdc00 && next <= 0xdfff) {
                    code = 0x10000 + ((code - 0xd800) << 10) + (next - 0xdc00);
                    i++;
                }
            }
            if (code < 0x80) {
                out.push(code);
            } else if (code < 0x800) {
                out.push(0xc0 | (code >> 6), 0x80 | (code & 0x3f));
            } else if (code < 0x10000) {
                out.push(0xe0 | (code >> 12), 0x80 | ((code >> 6) & 0x3f), 0x80 | (code & 0x3f));
            } else {
                out.push(
                    0xf0 | (code >> 18),
                    0x80 | ((code >> 12) & 0x3f),
                    0x80 | ((code >> 6) & 0x3f),
                    0x80 | (code & 0x3f)
                );
            }
        }
        return new Uint8Array(out);
    }

    function normalizeEccLevel(eccLevel) {
        const key = String(eccLevel || 'M').trim().toUpperCase();
        if (Object.prototype.hasOwnProperty.call(ECC_FORMAT_BITS, key)) {
            return key;
        }
        return 'M';
    }

    function getTotalDataCodewords(version, eccLevel) {
        const spec = RS_BLOCK_TABLE[eccLevel][version];
        return spec[1] * spec[2] + spec[3] * spec[4];
    }

    function chooseVersion(byteLength, eccLevel) {
        for (let v = MIN_VERSION; v <= MAX_VERSION; v++) {
            const countBits = v <= 9 ? 8 : 16;
            const requiredBits = 4 + countBits + byteLength * 8;
            const capacityBits = getTotalDataCodewords(v, eccLevel) * 8;
            if (requiredBits <= capacityBits) {
                return v;
            }
        }
        throw new RangeError(
            'QR payload too long (' + byteLength + ' UTF-8 bytes) for ISO/IEC 18004 Versions 1-10 at ECC ' + eccLevel
        );
    }

    function pushBits(bitArray, value, bitCount) {
        for (let i = bitCount - 1; i >= 0; i--) {
            bitArray.push((value >>> i) & 1);
        }
    }

    function buildDataCodewords(utf8Bytes, version, eccLevel) {
        const totalDataCodewords = getTotalDataCodewords(version, eccLevel);
        const totalDataBits = totalDataCodewords * 8;
        const countBits = version <= 9 ? 8 : 16;
        const bits = [];

        // Mode indicator: 0100 (Byte mode)
        pushBits(bits, 0x4, 4);
        // Character count indicator
        pushBits(bits, utf8Bytes.length, countBits);
        // UTF-8 payload bytes
        for (let i = 0; i < utf8Bytes.length; i++) {
            pushBits(bits, utf8Bytes[i], 8);
        }
        // Terminator (up to 4 zero bits)
        const termLen = Math.min(4, totalDataBits - bits.length);
        for (let i = 0; i < termLen; i++) {
            bits.push(0);
        }
        // Pad to byte boundary
        while (bits.length % 8 !== 0) {
            bits.push(0);
        }

        const codewords = new Uint8Array(totalDataCodewords);
        let cwIndex = 0;
        for (let i = 0; i < bits.length; i += 8) {
            let b = 0;
            for (let j = 0; j < 8; j++) {
                b = (b << 1) | bits[i + j];
            }
            codewords[cwIndex++] = b;
        }

        // Pad remaining capacity with alternating 0xEC, 0x11
        let padToggle = 0;
        while (cwIndex < totalDataCodewords) {
            codewords[cwIndex++] = padToggle === 0 ? 0xec : 0x11;
            padToggle ^= 1;
        }
        return codewords;
    }

    function buildInterleavedCodewords(dataCodewords, version, eccLevel) {
        const spec = RS_BLOCK_TABLE[eccLevel][version];
        const ecLen = spec[0];
        const g1Blocks = spec[1];
        const g1DataLen = spec[2];
        const g2Blocks = spec[3];
        const g2DataLen = spec[4];

        const blocks = [];
        let offset = 0;

        for (let i = 0; i < g1Blocks; i++) {
            const slice = dataCodewords.subarray(offset, offset + g1DataLen);
            offset += g1DataLen;
            blocks.push({ data: slice, ecc: computeRsEcc(slice, ecLen) });
        }
        for (let i = 0; i < g2Blocks; i++) {
            const slice = dataCodewords.subarray(offset, offset + g2DataLen);
            offset += g2DataLen;
            blocks.push({ data: slice, ecc: computeRsEcc(slice, ecLen) });
        }

        const maxDataLen = Math.max(g1DataLen, g2DataLen);
        const totalBlocks = g1Blocks + g2Blocks;
        const result = new Uint8Array(dataCodewords.length + totalBlocks * ecLen);
        let outIdx = 0;

        // Interleave data codewords across all blocks
        for (let i = 0; i < maxDataLen; i++) {
            for (let b = 0; b < blocks.length; b++) {
                if (i < blocks[b].data.length) {
                    result[outIdx++] = blocks[b].data[i];
                }
            }
        }
        // Interleave ECC codewords across all blocks
        for (let i = 0; i < ecLen; i++) {
            for (let b = 0; b < blocks.length; b++) {
                result[outIdx++] = blocks[b].ecc[i];
            }
        }
        return result;
    }

    function createMatrix(size, fillVal) {
        const m = new Array(size);
        for (let r = 0; r < size; r++) {
            const row = new Array(size);
            for (let c = 0; c < size; c++) {
                row[c] = fillVal;
            }
            m[r] = row;
        }
        return m;
    }

    function cloneMatrix(matrix) {
        const size = matrix.length;
        const copy = new Array(size);
        for (let r = 0; r < size; r++) {
            copy[r] = matrix[r].slice();
        }
        return copy;
    }

    function setFunctionModule(modules, isFunction, r, c, isDark) {
        modules[r][c] = Boolean(isDark);
        isFunction[r][c] = true;
    }

    function drawFinderPattern(modules, isFunction, topRow, leftCol) {
        const size = modules.length;
        for (let dr = -1; dr <= 7; dr++) {
            const r = topRow + dr;
            if (r < 0 || r >= size) continue;
            for (let dc = -1; dc <= 7; dc++) {
                const c = leftCol + dc;
                if (c < 0 || c >= size) continue;
                const dist = Math.max(Math.abs(dr - 3), Math.abs(dc - 3));
                setFunctionModule(modules, isFunction, r, c, dist !== 2 && dist !== 4);
            }
        }
    }

    function drawAlignmentPattern(modules, isFunction, centerRow, centerCol) {
        for (let dr = -2; dr <= 2; dr++) {
            for (let dc = -2; dc <= 2; dc++) {
                const dist = Math.max(Math.abs(dr), Math.abs(dc));
                setFunctionModule(modules, isFunction, centerRow + dr, centerCol + dc, dist !== 1);
            }
        }
    }

    function computeFormatBits(eccLevel, maskPattern) {
        const data = (ECC_FORMAT_BITS[eccLevel] << 3) | (maskPattern & 0x7);
        let rem = data << 10;
        for (let i = 14; i >= 10; i--) {
            if ((rem >>> i) & 1) {
                rem ^= 0x537 << (i - 10);
            }
        }
        return ((data << 10) | rem) ^ 0x5412;
    }

    function drawFormatBits(modules, isFunction, eccLevel, maskPattern) {
        const size = modules.length;
        const bits = computeFormatBits(eccLevel, maskPattern);

        // First copy around top-left finder
        for (let i = 0; i <= 5; i++) {
            setFunctionModule(modules, isFunction, i, 8, ((bits >>> i) & 1) !== 0);
        }
        setFunctionModule(modules, isFunction, 7, 8, ((bits >>> 6) & 1) !== 0);
        setFunctionModule(modules, isFunction, 8, 8, ((bits >>> 7) & 1) !== 0);
        setFunctionModule(modules, isFunction, 8, 7, ((bits >>> 8) & 1) !== 0);
        for (let i = 9; i <= 14; i++) {
            setFunctionModule(modules, isFunction, 8, 14 - i, ((bits >>> i) & 1) !== 0);
        }

        // Second copy split across top-right and bottom-left finders
        for (let i = 0; i <= 7; i++) {
            setFunctionModule(modules, isFunction, 8, size - 1 - i, ((bits >>> i) & 1) !== 0);
        }
        for (let i = 8; i <= 14; i++) {
            setFunctionModule(modules, isFunction, size - 15 + i, 8, ((bits >>> i) & 1) !== 0);
        }
        // Always-dark fixed module (4*version + 9, 8) === (size - 8, 8)
        setFunctionModule(modules, isFunction, size - 8, 8, true);
    }

    function computeVersionBits(version) {
        let rem = version << 12;
        for (let i = 17; i >= 12; i--) {
            if ((rem >>> i) & 1) {
                rem ^= 0x1f25 << (i - 12);
            }
        }
        return (version << 12) | rem;
    }

    function drawVersionBits(modules, isFunction, version) {
        if (version < 7) {
            return;
        }
        const size = modules.length;
        const bits = computeVersionBits(version);
        for (let i = 0; i < 18; i++) {
            const isDark = ((bits >>> i) & 1) !== 0;
            const a = size - 11 + (i % 3);
            const b = Math.floor(i / 3);
            setFunctionModule(modules, isFunction, a, b, isDark);
            setFunctionModule(modules, isFunction, b, a, isDark);
        }
    }

    function drawFunctionPatterns(modules, isFunction, version, eccLevel) {
        const size = modules.length;

        // Timing patterns (drawn first so finder/alignment sit cleanly over ends)
        for (let i = 0; i < size; i++) {
            setFunctionModule(modules, isFunction, 6, i, i % 2 === 0);
            setFunctionModule(modules, isFunction, i, 6, i % 2 === 0);
        }

        // 3 Finder patterns + 1-module white separators
        drawFinderPattern(modules, isFunction, 0, 0);
        drawFinderPattern(modules, isFunction, 0, size - 7);
        drawFinderPattern(modules, isFunction, size - 7, 0);

        // Alignment patterns (version >= 2)
        const alignCoords = ALIGNMENT_PATTERNS[version] || [];
        const nAlign = alignCoords.length;
        for (let i = 0; i < nAlign; i++) {
            for (let j = 0; j < nAlign; j++) {
                // Skip the three corners occupied by finder patterns
                if ((i === 0 && j === 0) || (i === 0 && j === nAlign - 1) || (i === nAlign - 1 && j === 0)) {
                    continue;
                }
                drawAlignmentPattern(modules, isFunction, alignCoords[i], alignCoords[j]);
            }
        }

        // Reserve format info (placeholder mask 0) and write version info (v >= 7)
        drawFormatBits(modules, isFunction, eccLevel, 0);
        drawVersionBits(modules, isFunction, version);
    }

    function placeCodewords(modules, isFunction, allCodewords) {
        const size = modules.length;
        const totalBits = allCodewords.length * 8;
        let bitIdx = 0;
        let upward = true;

        for (let right = size - 1; right >= 1; right -= 2) {
            if (right === 6) {
                right = 5; // Skip vertical timing pattern column 6
            }
            for (let step = 0; step < size; step++) {
                const r = upward ? (size - 1 - step) : step;
                for (let j = 0; j < 2; j++) {
                    const c = right - j;
                    if (!isFunction[r][c]) {
                        let bit = false;
                        if (bitIdx < totalBits) {
                            bit = ((allCodewords[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) !== 0;
                        }
                        modules[r][c] = bit;
                        bitIdx++;
                    }
                }
            }
            upward = !upward;
        }
    }

    function shouldInvertMask(maskPattern, r, c) {
        switch (maskPattern) {
            case 0: return ((r + c) % 2) === 0;
            case 1: return (r % 2) === 0;
            case 2: return (c % 3) === 0;
            case 3: return ((r + c) % 3) === 0;
            case 4: return ((Math.floor(r / 2) + Math.floor(c / 3)) % 2) === 0;
            case 5: return ((r * c) % 2) + ((r * c) % 3) === 0;
            case 6: return ((((r * c) % 2) + ((r * c) % 3)) % 2) === 0;
            case 7: return ((((r + c) % 2) + ((r * c) % 3)) % 2) === 0;
            default: return false;
        }
    }

    function applyMask(baseModules, isFunction, maskPattern, eccLevel) {
        const size = baseModules.length;
        const masked = cloneMatrix(baseModules);
        for (let r = 0; r < size; r++) {
            for (let c = 0; c < size; c++) {
                if (!isFunction[r][c] && shouldInvertMask(maskPattern, r, c)) {
                    masked[r][c] = !masked[r][c];
                }
            }
        }
        drawFormatBits(masked, isFunction, eccLevel, maskPattern);
        return masked;
    }

    function hasFinderLikePattern(line, startIdx) {
        // Matches 10111010000 or 00001011101 (length 11)
        const p1 = (
            line[startIdx] && !line[startIdx + 1] && line[startIdx + 2] &&
            line[startIdx + 3] && line[startIdx + 4] && !line[startIdx + 5] &&
            line[startIdx + 6] && !line[startIdx + 7] && !line[startIdx + 8] &&
            !line[startIdx + 9] && !line[startIdx + 10]
        );
        if (p1) return true;
        return (
            !line[startIdx] && !line[startIdx + 1] && !line[startIdx + 2] &&
            !line[startIdx + 3] && line[startIdx + 4] && !line[startIdx + 5] &&
            line[startIdx + 6] && line[startIdx + 7] && line[startIdx + 8] &&
            !line[startIdx + 9] && line[startIdx + 10]
        );
    }

    function evaluatePenalty(modules) {
        const size = modules.length;
        let penalty = 0;

        // Rule 1 & Rule 3 — Rows
        for (let r = 0; r < size; r++) {
            const row = modules[r];
            let runColor = row[0];
            let runLen = 1;
            for (let c = 1; c < size; c++) {
                if (row[c] === runColor) {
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
            for (let c = 0; c <= size - 11; c++) {
                if (hasFinderLikePattern(row, c)) {
                    penalty += 40;
                }
            }
        }

        // Rule 1 & Rule 3 — Columns
        const colBuf = new Array(size);
        for (let c = 0; c < size; c++) {
            for (let r = 0; r < size; r++) {
                colBuf[r] = modules[r][c];
            }
            let runColor = colBuf[0];
            let runLen = 1;
            for (let r = 1; r < size; r++) {
                if (colBuf[r] === runColor) {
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
            for (let r = 0; r <= size - 11; r++) {
                if (hasFinderLikePattern(colBuf, r)) {
                    penalty += 40;
                }
            }
        }

        // Rule 2 — 2x2 same-color blocks
        for (let r = 0; r < size - 1; r++) {
            for (let c = 0; c < size - 1; c++) {
                const color = modules[r][c];
                if (
                    color === modules[r][c + 1] &&
                    color === modules[r + 1][c] &&
                    color === modules[r + 1][c + 1]
                ) {
                    penalty += 3;
                }
            }
        }

        // Rule 4 — Dark/Light proportion balance
        let darkCount = 0;
        for (let r = 0; r < size; r++) {
            for (let c = 0; c < size; c++) {
                if (modules[r][c]) {
                    darkCount++;
                }
            }
        }
        const total = size * size;
        const k = Math.floor(Math.abs(darkCount * 20 - total * 10) / total);
        penalty += k * 10;

        return penalty;
    }

    function encode(text, eccLevel) {
        const level = normalizeEccLevel(eccLevel);
        const utf8Bytes = encodeUtf8(text);
        const version = chooseVersion(utf8Bytes.length, level);
        const size = 17 + version * 4;

        const dataCodewords = buildDataCodewords(utf8Bytes, version, level);
        const allCodewords = buildInterleavedCodewords(dataCodewords, version, level);

        const baseModules = createMatrix(size, false);
        const isFunction = createMatrix(size, false);
        drawFunctionPatterns(baseModules, isFunction, version, level);
        placeCodewords(baseModules, isFunction, allCodewords);

        let bestMask = 0;
        let bestPenalty = Infinity;
        let bestModules = null;
        for (let mask = 0; mask < 8; mask++) {
            const candidate = applyMask(baseModules, isFunction, mask, level);
            const score = evaluatePenalty(candidate);
            if (score < bestPenalty) {
                bestPenalty = score;
                bestMask = mask;
                bestModules = candidate;
            }
        }

        return {
            version: version,
            size: size,
            eccLevel: level,
            mask: bestMask,
            byteLength: utf8Bytes.length,
            modules: bestModules
        };
    }

    function escapeXmlAttr(str) {
        return String(str)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function toSvg(text, options) {
        const opts = options || {};
        const eccLevel = normalizeEccLevel(opts.eccLevel || 'M');
        const margin = Number.isInteger(opts.margin) && opts.margin >= 0 ? opts.margin : 4;
        const darkColor = opts.darkColor || '#000000';
        const lightColor = opts.lightColor || '#ffffff';

        const qr = encode(text, eccLevel);
        const size = qr.size;
        const viewSize = size + margin * 2;
        const pathParts = [];

        for (let r = 0; r < size; r++) {
            const row = qr.modules[r];
            let c = 0;
            while (c < size) {
                if (!row[c]) {
                    c++;
                    continue;
                }
                const startC = c;
                while (c < size && row[c]) {
                    c++;
                }
                const runW = c - startC;
                pathParts.push('M' + (startC + margin) + ',' + (r + margin) + 'h' + runW + 'v1h-' + runW + 'z');
            }
        }

        const sizeAttrs = (opts.width ? ' width="' + escapeXmlAttr(opts.width) + '"' : '') +
            (opts.height ? ' height="' + escapeXmlAttr(opts.height) + '"' : '');
        const titleEl = opts.title ? '<title>' + escapeXmlAttr(opts.title) + '</title>' : '';

        return (
            '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + viewSize + ' ' + viewSize + '"' +
            sizeAttrs + ' shape-rendering="crispEdges" role="img" aria-label="CrowdOS QR Code">' +
            titleEl +
            '<rect width="' + viewSize + '" height="' + viewSize + '" fill="' + escapeXmlAttr(lightColor) + '"/>' +
            '<path d="' + pathParts.join('') + '" fill="' + escapeXmlAttr(darkColor) + '"/>' +
            '</svg>'
        );
    }

    const api = {
        encode: encode,
        toSvg: toSvg
    };

    if (typeof root !== 'undefined' && root) {
        root.CrowdOSQrCode = api;
    }
    if (typeof module !== 'undefined' && module.exports) {
        module.exports = api;
    }
})(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this));
