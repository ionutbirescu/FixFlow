package com.fixflow.write.report;

import com.fixflow.contracts.model.ReportStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * One upload, in the {@code reports} table. S1 inserts it as {@code PENDING}; S2's webhook later sets it to
 * {@code DONE} or {@code FAILED}.
 */
@Entity
@Table(name = "reports")
public class ReportEntity {

    @Id
    private UUID id;

    @Column(name = "machine_id", nullable = false)
    private UUID machineId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "image_id", nullable = false, unique = true)
    private UUID imageId;

    @Column(nullable = false, columnDefinition = "text")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ReportStatus status;

    /** Why the AI failed; only set when {@code FAILED} */
    @Column(columnDefinition = "text")
    private String error;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Set together with {@code DONE} or {@code FAILED} */
    @Column(name = "completed_at")
    private Instant completedAt;

    protected ReportEntity() {
        // for JPA
    }

    /** A new {@code PENDING} report. */
    public ReportEntity(UUID id, UUID machineId, UUID userId, UUID imageId, String description, Instant createdAt) {
        this.id = id;
        this.machineId = machineId;
        this.userId = userId;
        this.imageId = imageId;
        this.description = description;
        this.status = ReportStatus.PENDING;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getMachineId() {
        return machineId;
    }

    public UUID getUserId() {
        return userId;
    }

    public UUID getImageId() {
        return imageId;
    }

    public String getDescription() {
        return description;
    }

    public ReportStatus getStatus() {
        return status;
    }

    public String getError() {
        return error;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
