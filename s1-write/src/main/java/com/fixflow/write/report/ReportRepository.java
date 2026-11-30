package com.fixflow.write.report;

import com.fixflow.contracts.model.ReportStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface ReportRepository extends JpaRepository<ReportEntity, UUID> {

    /** Moves a {@code PENDING} report to {@code status}; returns 0 when it isn't {@code PENDING} (or doesn't exist). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE ReportEntity r
            SET r.status = :status, r.error = :error, r.completedAt = :completedAt
            WHERE r.id = :id AND r.status = com.fixflow.contracts.model.ReportStatus.PENDING
            """)
    int completeIfPending(@Param("id") UUID id, @Param("status") ReportStatus status,
                          @Param("error") String error, @Param("completedAt") Instant completedAt);

    boolean existsByMachineId(UUID machineId);
}
