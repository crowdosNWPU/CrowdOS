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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * Pure-JDK image forensics & anti-cheat analyzer computing cryptographic SHA-256 fingerprints
 * and extracting JPEG APP1 EXIF metadata (capture timestamp, camera Make/Model, and WGS84 GPS
 * coordinates) with strict bounds checking and zero external library dependencies.
 */
public final class ImageAntiCheatAnalyzer {

    public static final String EXIF_SOURCE_VERIFIED = "EXIF_VERIFIED";
    public static final String EXIF_SOURCE_CLIENT_META = "CLIENT_META";
    public static final String EXIF_SOURCE_BROWSER_GPS_ONLY = "BROWSER_GPS_ONLY";
    public static final String EXIF_SOURCE_NONE = "NO_EXIF";

    private static final DateTimeFormatter EXIF_DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss");

    private static final int TAG_MAKE = 0x010F;
    private static final int TAG_MODEL = 0x0110;
    private static final int TAG_EXIF_IFD = 0x8769;
    private static final int TAG_GPS_IFD = 0x8825;
    private static final int TAG_DATETIME_ORIGINAL = 0x9003;
    private static final int TAG_DATETIME_DIGITIZED = 0x9004;
    private static final int TAG_GPS_LAT_REF = 0x0001;
    private static final int TAG_GPS_LAT = 0x0002;
    private static final int TAG_GPS_LNG_REF = 0x0003;
    private static final int TAG_GPS_LNG = 0x0004;

    private static final int TYPE_ASCII = 2;
    private static final int TYPE_SHORT = 3;
    private static final int TYPE_LONG = 4;
    private static final int TYPE_RATIONAL = 5;

    private ImageAntiCheatAnalyzer() {
    }

    /**
     * Immutable analysis result for an uploaded photo payload.
     */
    public static final class ImageForensics {
        private final String sha256;
        private final Long exifTakenAt;
        private final Double exifLat;
        private final Double exifLng;
        private final String exifDevice;
        private final String exifSource;

        public ImageForensics(
                String sha256,
                Long exifTakenAt,
                Double exifLat,
                Double exifLng,
                String exifDevice,
                String exifSource) {
            this.sha256 = sha256;
            this.exifTakenAt = exifTakenAt;
            this.exifLat = exifLat;
            this.exifLng = exifLng;
            this.exifDevice = exifDevice;
            this.exifSource = exifSource;
        }

        public String getSha256() {
            return sha256;
        }

        public Long getExifTakenAt() {
            return exifTakenAt;
        }

        public Double getExifLat() {
            return exifLat;
        }

        public Double getExifLng() {
            return exifLng;
        }

        public String getExifDevice() {
            return exifDevice;
        }

        public String getExifSource() {
            return exifSource;
        }
    }

    /**
     * Computes lowercase hex SHA-256 digest of raw bytes.
     *
     * @param bytes raw byte array
     * @return 64-character hex string
     */
    public static String sha256Hex(byte[] bytes) {
        if (bytes == null) {
            return "";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                int v = b & 0xFF;
                if (v < 16) {
                    sb.append('0');
                }
                sb.append(Integer.toHexString(v));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 digest unavailable", e);
        }
    }

    /**
     * Analyzes raw image bytes for SHA-256 hash and JPEG EXIF capture time, device, and GPS.
     * Never throws on malformed or non-JPEG input.
     *
     * @param bytes raw image bytes
     * @return extracted forensics
     */
    public static ImageForensics analyze(byte[] bytes) {
        String sha256 = sha256Hex(bytes);
        if (bytes == null || bytes.length < 16) {
            return new ImageForensics(sha256, null, null, null, null, EXIF_SOURCE_NONE);
        }
        if ((bytes[0] & 0xFF) != 0xFF || (bytes[1] & 0xFF) != 0xD8) {
            return new ImageForensics(sha256, null, null, null, null, EXIF_SOURCE_NONE);
        }

        try {
            int pos = 2;
            while (pos + 4 <= bytes.length) {
                if ((bytes[pos] & 0xFF) != 0xFF) {
                    break;
                }
                while (pos < bytes.length && (bytes[pos] & 0xFF) == 0xFF) {
                    pos++;
                }
                if (pos >= bytes.length) {
                    break;
                }
                int marker = bytes[pos++] & 0xFF;
                if (marker == 0xDA || marker == 0xD9) {
                    break; // Start of Scan or End of Image
                }
                if (pos + 2 > bytes.length) {
                    break;
                }
                int segLen = readUInt16BE(bytes, pos);
                if (segLen < 2 || pos + segLen > bytes.length) {
                    break;
                }
                if (marker == 0xE1 && segLen >= 16) {
                    int segStart = pos + 2;
                    int segEnd = pos + segLen;
                    if (isExifHeader(bytes, segStart, segEnd)) {
                        ImageForensics parsed = parseTiff(bytes, segStart + 6, segEnd, sha256);
                        if (parsed != null) {
                            return parsed;
                        }
                    }
                }
                pos += segLen;
            }
        } catch (RuntimeException ignored) {
            // Gracefully degrade on malformed JPEG segments
        }

        return new ImageForensics(sha256, null, null, null, null, EXIF_SOURCE_NONE);
    }

    private static boolean isExifHeader(byte[] data, int offset, int limit) {
        return offset + 6 <= limit
                && data[offset] == 'E'
                && data[offset + 1] == 'x'
                && data[offset + 2] == 'i'
                && data[offset + 3] == 'f'
                && data[offset + 4] == 0
                && data[offset + 5] == 0;
    }

    private static ImageForensics parseTiff(byte[] data, int tiffStart, int limit, String sha256) {
        if (tiffStart + 8 > limit) {
            return null;
        }
        boolean littleEndian;
        if (data[tiffStart] == 'I' && data[tiffStart + 1] == 'I') {
            littleEndian = true;
        } else if (data[tiffStart] == 'M' && data[tiffStart + 1] == 'M') {
            littleEndian = false;
        } else {
            return null;
        }

        int magic = readUInt16(data, tiffStart + 2, littleEndian);
        if (magic != 42) {
            return null;
        }
        long ifd0Rel = readUInt32(data, tiffStart + 4, littleEndian);
        if (ifd0Rel < 8 || tiffStart + ifd0Rel + 2 > limit) {
            return null;
        }

        String make = null;
        String model = null;
        long exifIfdRel = -1;
        long gpsIfdRel = -1;

        int ifd0Offset = (int) (tiffStart + ifd0Rel);
        int entryCount = readUInt16(data, ifd0Offset, littleEndian);
        int cursor = ifd0Offset + 2;
        for (int i = 0; i < entryCount && cursor + 12 <= limit; i++, cursor += 12) {
            int tag = readUInt16(data, cursor, littleEndian);
            int type = readUInt16(data, cursor + 2, littleEndian);
            long count = readUInt32(data, cursor + 4, littleEndian);
            if (tag == TAG_MAKE && type == TYPE_ASCII) {
                make = readAsciiTag(data, tiffStart, cursor + 8, count, limit, littleEndian);
            } else if (tag == TAG_MODEL && type == TYPE_ASCII) {
                model = readAsciiTag(data, tiffStart, cursor + 8, count, limit, littleEndian);
            } else if (tag == TAG_EXIF_IFD && (type == TYPE_LONG || type == TYPE_SHORT)) {
                exifIfdRel = readScalarInt(data, cursor + 8, type, littleEndian);
            } else if (tag == TAG_GPS_IFD && (type == TYPE_LONG || type == TYPE_SHORT)) {
                gpsIfdRel = readScalarInt(data, cursor + 8, type, littleEndian);
            }
        }

        Long takenAt = null;
        if (exifIfdRel >= 8 && tiffStart + exifIfdRel + 2 <= limit) {
            int exifOffset = (int) (tiffStart + exifIfdRel);
            int exifCount = readUInt16(data, exifOffset, littleEndian);
            int c = exifOffset + 2;
            String dtOrig = null;
            String dtDig = null;
            for (int i = 0; i < exifCount && c + 12 <= limit; i++, c += 12) {
                int tag = readUInt16(data, c, littleEndian);
                int type = readUInt16(data, c + 2, littleEndian);
                long count = readUInt32(data, c + 4, littleEndian);
                if (tag == TAG_DATETIME_ORIGINAL && type == TYPE_ASCII) {
                    dtOrig = readAsciiTag(data, tiffStart, c + 8, count, limit, littleEndian);
                } else if (tag == TAG_DATETIME_DIGITIZED && type == TYPE_ASCII) {
                    dtDig = readAsciiTag(data, tiffStart, c + 8, count, limit, littleEndian);
                }
            }
            takenAt = parseExifTimestamp(dtOrig != null ? dtOrig : dtDig);
        }

        Double gpsLat = null;
        Double gpsLng = null;
        if (gpsIfdRel >= 8 && tiffStart + gpsIfdRel + 2 <= limit) {
            int gpsOffset = (int) (tiffStart + gpsIfdRel);
            int gpsCount = readUInt16(data, gpsOffset, littleEndian);
            int c = gpsOffset + 2;
            String latRef = null;
            String lngRef = null;
            Double rawLat = null;
            Double rawLng = null;
            for (int i = 0; i < gpsCount && c + 12 <= limit; i++, c += 12) {
                int tag = readUInt16(data, c, littleEndian);
                int type = readUInt16(data, c + 2, littleEndian);
                long count = readUInt32(data, c + 4, littleEndian);
                if (tag == TAG_GPS_LAT_REF && type == TYPE_ASCII) {
                    latRef = readAsciiTag(data, tiffStart, c + 8, count, limit, littleEndian);
                } else if (tag == TAG_GPS_LNG_REF && type == TYPE_ASCII) {
                    lngRef = readAsciiTag(data, tiffStart, c + 8, count, limit, littleEndian);
                } else if (tag == TAG_GPS_LAT && type == TYPE_RATIONAL && count == 3) {
                    rawLat = readDmsRational(data, tiffStart, c + 8, limit, littleEndian);
                } else if (tag == TAG_GPS_LNG && type == TYPE_RATIONAL && count == 3) {
                    rawLng = readDmsRational(data, tiffStart, c + 8, limit, littleEndian);
                }
            }
            if (rawLat != null && rawLng != null) {
                double latVal = ("S".equalsIgnoreCase(latRef)) ? -rawLat.doubleValue() : rawLat.doubleValue();
                double lngVal = ("W".equalsIgnoreCase(lngRef)) ? -rawLng.doubleValue() : rawLng.doubleValue();
                if (GeoUtils.isValidLatLng(Double.valueOf(latVal), Double.valueOf(lngVal))) {
                    gpsLat = Double.valueOf(GeoUtils.round6(latVal));
                    gpsLng = Double.valueOf(GeoUtils.round6(lngVal));
                }
            }
        }

        String device = formatDevice(make, model);
        boolean hasVerified = takenAt != null || (gpsLat != null && gpsLng != null) || device != null;
        return new ImageForensics(
                sha256,
                takenAt,
                gpsLat,
                gpsLng,
                device,
                hasVerified ? EXIF_SOURCE_VERIFIED : EXIF_SOURCE_NONE
        );
    }

    private static String formatDevice(String make, String model) {
        String cleanMake = make == null ? "" : make.trim();
        String cleanModel = model == null ? "" : model.trim();
        if (cleanMake.isEmpty() && cleanModel.isEmpty()) {
            return null;
        }
        if (cleanMake.isEmpty()) {
            return cleanModel;
        }
        if (cleanModel.isEmpty()) {
            return cleanMake;
        }
        if (cleanModel.toLowerCase().startsWith(cleanMake.toLowerCase())) {
            return cleanModel;
        }
        return cleanMake + " " + cleanModel;
    }

    private static Long parseExifTimestamp(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() < 19) {
            return null;
        }
        String candidate = trimmed.substring(0, 19);
        try {
            LocalDateTime ldt = LocalDateTime.parse(candidate, EXIF_DATE_FORMAT);
            return Long.valueOf(ldt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static String readAsciiTag(
            byte[] data, int tiffStart, int valueFieldPos, long count, int limit, boolean littleEndian) {
        if (count <= 0 || count > 256) {
            return null;
        }
        int len = (int) count;
        int start;
        if (len <= 4) {
            start = valueFieldPos;
        } else {
            long rel = readUInt32(data, valueFieldPos, littleEndian);
            if (rel < 0 || tiffStart + rel + len > limit) {
                return null;
            }
            start = (int) (tiffStart + rel);
        }
        if (start < 0 || start + len > limit) {
            return null;
        }
        int end = start + len;
        while (end > start && data[end - 1] == 0) {
            end--;
        }
        if (end <= start) {
            return null;
        }
        String text = new String(data, start, end - start, StandardCharsets.UTF_8).trim();
        return text.isEmpty() ? null : text;
    }

    private static Double readDmsRational(
            byte[] data, int tiffStart, int valueFieldPos, int limit, boolean littleEndian) {
        long rel = readUInt32(data, valueFieldPos, littleEndian);
        if (rel < 0 || tiffStart + rel + 24 > limit) {
            return null;
        }
        int base = (int) (tiffStart + rel);
        double deg = readRational(data, base, littleEndian);
        double min = readRational(data, base + 8, littleEndian);
        double sec = readRational(data, base + 16, littleEndian);
        if (!Double.isFinite(deg) || !Double.isFinite(min) || !Double.isFinite(sec)) {
            return null;
        }
        return Double.valueOf(deg + (min / 60.0) + (sec / 3600.0));
    }

    private static double readRational(byte[] data, int offset, boolean littleEndian) {
        long num = readUInt32(data, offset, littleEndian);
        long den = readUInt32(data, offset + 4, littleEndian);
        if (den == 0L) {
            return Double.NaN;
        }
        return (double) num / (double) den;
    }

    private static long readScalarInt(byte[] data, int offset, int type, boolean littleEndian) {
        if (type == TYPE_SHORT) {
            return readUInt16(data, offset, littleEndian);
        }
        return readUInt32(data, offset, littleEndian);
    }

    private static int readUInt16BE(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 8) | (data[offset + 1] & 0xFF);
    }

    private static int readUInt16(byte[] data, int offset, boolean littleEndian) {
        if (littleEndian) {
            return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
        }
        return ((data[offset] & 0xFF) << 8) | (data[offset + 1] & 0xFF);
    }

    private static long readUInt32(byte[] data, int offset, boolean littleEndian) {
        if (littleEndian) {
            return (data[offset] & 0xFFL)
                    | ((data[offset + 1] & 0xFFL) << 8)
                    | ((data[offset + 2] & 0xFFL) << 16)
                    | ((data[offset + 3] & 0xFFL) << 24);
        }
        return ((data[offset] & 0xFFL) << 24)
                | ((data[offset + 1] & 0xFFL) << 16)
                | ((data[offset + 2] & 0xFFL) << 8)
                | (data[offset + 3] & 0xFFL);
    }
}
