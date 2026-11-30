package com.fixflow.write.image;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Saves uploads to the shared images directory as {@code <uuid>.<ext>}, where S2 reads them. */
@Component
@EnableConfigurationProperties(ImageProperties.class)
public class ImageStorage {

    private static final Logger log = LoggerFactory.getLogger(ImageStorage.class);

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
        try {
            Files.copy(content, target); // fails if the file exists
        } catch (IOException e) {
            if (!(e instanceof FileAlreadyExistsException)) {
                delete(target); // don't leave half a file behind
            }
            throw e;
        }
        return target;
    }

    /** Removes a saved image, e.g. when its database rows could not be saved. Never throws. */
    public void delete(Path file) {
        try {
            if (Files.deleteIfExists(file)) {
                log.info("Deleted {}", file);
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Could not delete {}; remove it by hand", file, e);
        }
    }

    public Path dir() {
        return dir;
    }
}
