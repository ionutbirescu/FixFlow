package com.fixflow.write.image;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Saves uploads to the shared images directory as {@code <uuid>.<ext>}, where S2 reads them. */
@Component
@EnableConfigurationProperties(ImageProperties.class)
public class ImageStorage {

    private final Path dir;

    public ImageStorage(ImageProperties properties) {
        this.dir = properties.dir().toAbsolutePath().normalize();
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create the images directory " + dir, e);
        }
    }

    /**
     * Writes the image to {@code <dir>/<id>.<ext>}. Never overwrites a file.
     *
     * @return the absolute path of the new file
     */
    public Path save(UUID id, ImageType type, InputStream content) throws IOException {
        Path target = dir.resolve(id + "." + type.extension());
        Files.copy(content, target); // fails if the file exists
        return target;
    }

    public Path dir() {
        return dir;
    }
}
