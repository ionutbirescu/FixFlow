package com.fixflow.write.image;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** An uploaded photo, in the {@code images} table. The file itself is on the shared volume, at {@code path}. */
@Entity
@Table(name = "images")
public class ImageEntity {

    @Id
    private UUID id;

    /** Where S1 saved the file, e.g. {@code /data/images/<id>.jpg}; S2 streams it from there */
    @Column(nullable = false, unique = true, length = 255)
    private String path;

    @Column(name = "content_type", nullable = false, length = 20)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ImageEntity() {
        // for JPA
    }

    public ImageEntity(UUID id, String path, String contentType, long sizeBytes, Instant createdAt) {
        this.id = id;
        this.path = path;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public String getPath() {
        return path;
    }

    public String getContentType() {
        return contentType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
