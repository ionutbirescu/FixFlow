package com.fixflow.write.image;

import java.util.Arrays;
import java.util.Optional;

/**
 * The image formats S1 accepts. The format is read from the file's first bytes, not from its name or the
 * {@code Content-Type} the browser sent, so a renamed file is still refused.
 */
public enum ImageType {

    JPEG("image/jpeg", "jpg", new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}),
    PNG("image/png", "png", new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});

    /** Enough bytes to recognize every format */
    public static final int SIGNATURE_LENGTH = 8;

    private final String contentType;
    private final String extension;
    private final byte[] signature;

    ImageType(String contentType, String extension, byte[] signature) {
        this.contentType = contentType;
        this.extension = extension;
        this.signature = signature;
    }

    /** As stored in {@code images.content_type} */
    public String contentType() {
        return contentType;
    }

    /** File extension, without the dot */
    public String extension() {
        return extension;
    }

    /** The format whose signature starts {@code header}, if any. */
    public static Optional<ImageType> detect(byte[] header) {
        return Arrays.stream(values()).filter(type -> type.matches(header)).findFirst();
    }

    private boolean matches(byte[] header) {
        if (header.length < signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if (header[i] != signature[i]) {
                return false;
            }
        }
        return true;
    }
}
