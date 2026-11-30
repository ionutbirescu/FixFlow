package com.fixflow.write.image;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.nio.file.Path;

/**
 * {@code fixflow.images.*}
 *
 * @param dir     where uploads are saved: the shared {@code images-data} volume, mounted at {@code /data/images}
 * @param maxSize largest accepted image: 10 MB, as in the {@code images.size_bytes} check
 */
@ConfigurationProperties("fixflow.images")
public record ImageProperties(Path dir, DataSize maxSize) {

    public ImageProperties {
        if (dir == null) {
            dir = Path.of("/data/images");
        }
        if (maxSize == null) {
            maxSize = DataSize.ofMegabytes(10);
        }
    }
}
