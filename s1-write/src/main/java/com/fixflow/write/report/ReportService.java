package com.fixflow.write.report;

import com.fixflow.contracts.event.ReportCreatedEvent;
import com.fixflow.write.error.ApiException;
import com.fixflow.write.image.ImageEntity;
import com.fixflow.write.image.ImageRepository;
import com.fixflow.write.image.ImageStorage;
import com.fixflow.write.machine.MachineRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fixflow.write.config.UploadExecutorConfig;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@Service
public class ReportService {

    private static final Logger log = LoggerFactory.getLogger(ReportService.class);

    private final MachineRepository machines;
    private final ImageRepository images;
    private final ReportRepository reports;
    private final ImageStorage storage;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final TaskExecutor uploadExecutor;
    private final ApplicationEventPublisher events;

    public ReportService(MachineRepository machines, ImageRepository images, ReportRepository reports,
                         ImageStorage storage, TransactionTemplate transaction, Clock clock,
                         @Qualifier(UploadExecutorConfig.UPLOAD_EXECUTOR) TaskExecutor uploadExecutor,
                         ApplicationEventPublisher events) {
        this.machines = machines;
        this.images = images;
        this.reports = reports;
        this.storage = storage;
        this.transaction = transaction;
        this.clock = clock;
        this.uploadExecutor = uploadExecutor;
        this.events = events;
    }

    /**
     * {@link #create} on the upload pool. The request thread is freed while the file and the rows are saved.
     *
     * @throws ApiException 503 right away when the pool and its queue are full
     */
    public CompletableFuture<UUID> createAsync(NewReport request) {
        try {
            return CompletableFuture.supplyAsync(() -> create(request), uploadExecutor);
        } catch (TaskRejectedException e) {
            log.warn("Upload refused: the upload pool and its queue are full");
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Too many uploads right now. Try again in a moment.");
        }
    }

    /**
     * Saves the image to the shared volume as {@code <uuid>.<ext>}, then inserts the {@code images} row and the
     * {@code PENDING} {@code reports} row in one transaction: either both rows are saved or neither is. If the
     * transaction fails, the file is deleted again. After the commit, {@code report.created} goes to Kafka.
     *
     * @return the new report's ID
     * @throws ApiException 400 when the machine doesn't exist
     */
    public UUID create(NewReport request) {
        if (!machines.existsById(request.machineId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Machine " + request.machineId() + " not found");
        }

        UUID imageId = UUID.randomUUID();
        UUID reportId = UUID.randomUUID();
        Path file = saveFile(imageId, request);
        // Postgres keeps microseconds: the event must carry the same createdAt that S2 will read from the row
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);

        try {
            transaction.executeWithoutResult(status -> {
                images.save(new ImageEntity(imageId, file.toString(), request.imageType().contentType(),
                        request.image().getSize(), now));
                reports.save(new ReportEntity(reportId, request.machineId(), request.userId(), imageId,
                        request.description(), now));
                // Held until the commit: ReportCreatedPublisher sends it to Kafka only if the rows are saved
                events.publishEvent(new ReportCreatedEvent(reportId, imageId, request.machineId(), request.userId(),
                        request.description(), now));
            });
        } catch (RuntimeException e) {
            // Nothing in the database points to the file, so nobody would ever read or delete it
            log.warn("Saving report {} failed; deleting its image {}", reportId, file.getFileName());
            storage.delete(file);
            throw e;
        }

        log.info("Report {} created by user {} for machine {} (image {}, {} bytes)",
                reportId, request.userId(), request.machineId(), file.getFileName(), request.image().getSize());
        return reportId;
    }

    private Path saveFile(UUID imageId, NewReport request) {
        try (InputStream content = request.image().getInputStream()) {
            return storage.save(imageId, request.imageType(), content);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save image " + imageId, e);
        }
    }
}
