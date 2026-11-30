package com.fixflow.write;

import java.util.Arrays;

/** Small byte arrays that start like real image files, for upload tests. */
public final class TestImages {

    public static final byte[] PNG = withHeader(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'}, 64);
    public static final byte[] JPEG = withHeader(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}, 64);
    public static final byte[] GIF = withHeader("GIF89a".getBytes(), 64);

    private TestImages() {
    }

    /** A PNG header followed by filler, {@code size} bytes in all. */
    public static byte[] png(int size) {
        return withHeader(PNG, size);
    }

    private static byte[] withHeader(byte[] header, int size) {
        byte[] bytes = Arrays.copyOf(header, Math.max(size, header.length));
        for (int i = header.length; i < bytes.length; i++) {
            bytes[i] = (byte) i;
        }
        return bytes;
    }
}
