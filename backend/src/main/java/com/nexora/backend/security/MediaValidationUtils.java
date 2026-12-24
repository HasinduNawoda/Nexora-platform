package com.nexora.backend.security;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

/**
 * Shared file validation and image sanitization utilities for uploaded images and media assets.
 */
public final class MediaValidationUtils {

    static final int MAX_IMAGE_WIDTH = 4096;
    static final int MAX_IMAGE_HEIGHT = 4096;
    static final long MAX_IMAGE_PIXELS = 16_000_000L;

    private static final Set<String> BLOCKED_EXTENSIONS = Set.of(
            ".svg", ".html", ".htm", ".xhtml", ".js", ".mjs", ".jsp", ".php", ".exe", ".sh", ".bat"
    );

    private MediaValidationUtils() {
    }

    public static String normalizeMimeType(String raw) {
        if (raw == null) {
            return "";
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "image/jpg" -> "image/jpeg";
            case "audio/mp3" -> "audio/mpeg";
            case "audio/x-wav" -> "audio/wav";
            default -> lower;
        };
    }

    public static boolean hasBlockedExtension(String filename) {
        if (filename == null) {
            return false;
        }
        String lower = filename.trim().toLowerCase(Locale.ROOT);
        for (String blocked : BLOCKED_EXTENSIONS) {
            if (lower.endsWith(blocked)) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasValidImageSignature(byte[] bytes, String mimeType) {
        if (bytes == null || bytes.length < 4) {
            return false;
        }
        return switch (mimeType) {
            case "image/png" -> bytes.length >= 8
                    && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50
                    && bytes[2] == 0x4E && bytes[3] == 0x47;
            case "image/jpeg" -> (bytes[0] & 0xFF) == 0xFF
                    && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
            case "image/gif" -> bytes.length >= 6
                    && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8';
            case "image/webp" -> bytes.length >= 16
                    && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P'
                    && bytes[12] == 'V' && bytes[13] == 'P' && bytes[14] == '8'
                    && (bytes[15] == ' ' || bytes[15] == 'L' || bytes[15] == 'X');
            default -> false;
        };
    }

    /**
     * Validates image dimensions before raster allocation (blocking pixel-flood OOM bombs),
     * re-encodes PNG/JPEG/GIF images to strip EXIF/polyglot payloads, and trims/validates WebP RIFF bounds.
     */
    public static byte[] sanitizeImageForStorage(byte[] bytes, String mimeType) {
        if (!hasValidImageSignature(bytes, mimeType)) {
            return null;
        }
        if ("image/webp".equals(mimeType)) {
            return sanitizeWebp(bytes);
        }
        String format = switch (mimeType) {
            case "image/png" -> "png";
            case "image/jpeg" -> "jpeg";
            case "image/gif" -> "gif";
            default -> null;
        };
        if (format == null) {
            return null;
        }
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (iis == null) {
                return null;
            }
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format);
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (!isWithinDimensionBounds(width, height)) {
                    return null;
                }
                BufferedImage decoded = reader.read(0);
                if (decoded == null || decoded.getWidth() <= 0 || decoded.getHeight() <= 0) {
                    return null;
                }
                BufferedImage target = decoded;
                if ("jpeg".equals(format) && decoded.getColorModel().hasAlpha()) {
                    target = new BufferedImage(decoded.getWidth(), decoded.getHeight(), BufferedImage.TYPE_INT_RGB);
                    Graphics2D g = target.createGraphics();
                    try {
                        g.drawImage(decoded, 0, 0, java.awt.Color.WHITE, null);
                    } finally {
                        g.dispose();
                    }
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (!ImageIO.write(target, format, out)) {
                    return null;
                }
                return out.toByteArray();
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    private static boolean isWithinDimensionBounds(int width, int height) {
        if (width <= 0 || height <= 0 || width > MAX_IMAGE_WIDTH || height > MAX_IMAGE_HEIGHT) {
            return false;
        }
        return ((long) width * (long) height) <= MAX_IMAGE_PIXELS;
    }

    private static final Set<String> SAFE_WEBP_CHUNKS = Set.of(
            "VP8 ", "VP8L", "VP8X", "ALPH", "ANIM", "ANMF"
    );

    private static byte[] sanitizeWebp(byte[] bytes) {
        if (bytes.length < 24) {
            return null;
        }
        long riffPayload = Integer.toUnsignedLong(readLittleEndianInt(bytes, 4));
        long exactLength = 8L + riffPayload;
        if (riffPayload < 12 || exactLength > bytes.length || exactLength > Integer.MAX_VALUE) {
            return null;
        }

        int width = 0;
        int height = 0;
        boolean sawImageChunk = false;
        ByteArrayOutputStream chunksOut = new ByteArrayOutputStream();

        int offset = 12;
        while (offset + 8 <= exactLength) {
            String fourCc = new String(bytes, offset, 4, java.nio.charset.StandardCharsets.US_ASCII);
            long chunkSize = Integer.toUnsignedLong(readLittleEndianInt(bytes, offset + 4));
            long dataStart = offset + 8L;
            long dataEnd = dataStart + chunkSize;
            long paddedSize = chunkSize + (chunkSize & 1L);
            long nextOffset = dataStart + paddedSize;

            if (dataEnd > exactLength || chunkSize > Integer.MAX_VALUE - 16) {
                return null;
            }
            // Allow an odd-sized final chunk at exact end without padding, then pad when re-emitting.
            if (nextOffset > exactLength) {
                if (dataEnd == exactLength) {
                    nextOffset = exactLength;
                } else {
                    return null;
                }
            }

            if ("VP8X".equals(fourCc)) {
                if (chunkSize < 10) {
                    return null;
                }
                width = 1 + readLittleEndian24(bytes, (int) dataStart + 4);
                height = 1 + readLittleEndian24(bytes, (int) dataStart + 7);
                sawImageChunk = true;
            } else if ("VP8L".equals(fourCc)) {
                if (chunkSize < 5 || (bytes[(int) dataStart] & 0xFF) != 0x2F) {
                    return null;
                }
                if (!sawImageChunk) {
                    int bits = readLittleEndianInt(bytes, (int) dataStart + 1);
                    width = 1 + (bits & 0x3FFF);
                    height = 1 + ((bits >>> 14) & 0x3FFF);
                }
                sawImageChunk = true;
            } else if ("VP8 ".equals(fourCc)) {
                if (chunkSize < 10 || (bytes[(int) dataStart + 3] & 0xFF) != 0x9D
                        || (bytes[(int) dataStart + 4] & 0xFF) != 0x01
                        || (bytes[(int) dataStart + 5] & 0xFF) != 0x2A) {
                    return null;
                }
                if (!sawImageChunk) {
                    width = readLittleEndian16(bytes, (int) dataStart + 6) & 0x3FFF;
                    height = readLittleEndian16(bytes, (int) dataStart + 8) & 0x3FFF;
                }
                sawImageChunk = true;
            }

            if (SAFE_WEBP_CHUNKS.contains(fourCc)) {
                chunksOut.write(bytes, offset, 8);
                int payloadLen = (int) chunkSize;
                if ("VP8X".equals(fourCc) && payloadLen >= 1) {
                    // Clear EXIF (0x08), XMP (0x04), and ICCP (0x20) flags because metadata chunks are stripped.
                    chunksOut.write(bytes[(int) dataStart] & ~0x2C);
                    if (payloadLen > 1) {
                        chunksOut.write(bytes, (int) dataStart + 1, payloadLen - 1);
                    }
                } else {
                    chunksOut.write(bytes, (int) dataStart, payloadLen);
                }
                if ((payloadLen & 1) == 1) {
                    chunksOut.write(0);
                }
            }

            offset = (int) nextOffset;
        }

        if (!sawImageChunk || !isWithinDimensionBounds(width, height) || chunksOut.size() == 0) {
            return null;
        }

        byte[] filteredChunks = chunksOut.toByteArray();
        int newRiffPayload = 4 + filteredChunks.length;
        byte[] result = new byte[8 + newRiffPayload];
        result[0] = 'R'; result[1] = 'I'; result[2] = 'F'; result[3] = 'F';
        result[4] = (byte) (newRiffPayload & 0xFF);
        result[5] = (byte) ((newRiffPayload >>> 8) & 0xFF);
        result[6] = (byte) ((newRiffPayload >>> 16) & 0xFF);
        result[7] = (byte) ((newRiffPayload >>> 24) & 0xFF);
        result[8] = 'W'; result[9] = 'E'; result[10] = 'B'; result[11] = 'P';
        System.arraycopy(filteredChunks, 0, result, 12, filteredChunks.length);
        return result;
    }

    private static int readLittleEndianInt(byte[] b, int off) {
        return (b[off] & 0xFF)
                | ((b[off + 1] & 0xFF) << 8)
                | ((b[off + 2] & 0xFF) << 16)
                | ((b[off + 3] & 0xFF) << 24);
    }

    private static int readLittleEndian24(byte[] b, int off) {
        return (b[off] & 0xFF)
                | ((b[off + 1] & 0xFF) << 8)
                | ((b[off + 2] & 0xFF) << 16);
    }

    private static int readLittleEndian16(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    public static boolean hasValidMediaSignature(byte[] bytes, String mimeType) {
        if (bytes == null || bytes.length < 4) {
            return false;
        }
        if (mimeType.startsWith("image/")) {
            return hasValidImageSignature(bytes, mimeType);
        }
        return switch (mimeType) {
            case "video/mp4", "audio/mp4" -> bytes.length >= 8
                    && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p';
            case "video/webm", "audio/webm" -> (bytes[0] & 0xFF) == 0x1A
                    && (bytes[1] & 0xFF) == 0x45 && (bytes[2] & 0xFF) == 0xDF && (bytes[3] & 0xFF) == 0xA3;
            case "audio/mpeg" -> (bytes[0] == 'I' && bytes[1] == 'D' && bytes[2] == '3')
                    || ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xE0) == 0xE0);
            case "audio/wav" -> bytes.length >= 12
                    && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'A' && bytes[10] == 'V' && bytes[11] == 'E';
            case "audio/ogg" -> bytes[0] == 'O' && bytes[1] == 'g' && bytes[2] == 'g' && bytes[3] == 'S';
            default -> false;
        };
    }
}
