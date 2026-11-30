package com.fixflow.write.report;

import com.fixflow.write.error.ApiException;
import com.fixflow.write.image.ImageEntity;
import com.fixflow.write.image.ImageRepository;
import com.fixflow.write.image.ImageStorage;
import com.fixflow.write.machine.MachineRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class ReportService {

    private static final Logger log = LoggerFactory.getLogger(ReportService.class);

    private final MachineRepository machines;
    private final ImageRepository images;
    private final ReportRepository reports;
    private final ImageStorage storage;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public ReportService(MachineRepository machines, ImageRepository images, ReportRepository reports,
                         ImageStorage storage, TransactionTemplate transaction, Clock clock) {
        this.machines = machines;
        this.images = images;
        this.reports = reports;
        this.storage = storage;
        this.transaction = transaction;
        this.clock = clock;
    }

    /**
     * Saves the image to the shared volume, then inserts the {@code images} row and the {@code PENDING}
     * {@code reports} row in one transaction.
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
        Instant now = clock.instant();

        transaction.executeWithoutResult(status -> {
            images.save(new ImageEntity(imageId, file.toString(), request.imageType().contentType(),
                    request.image().getSize(), now));
            reports.save(new ReportEntity(reportId, request.machineId(), request.userId(), imageId,
                    request.description(), now));
        });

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
