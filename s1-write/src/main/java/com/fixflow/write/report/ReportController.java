package com.fixflow.write.report;

import com.fixflow.contracts.api.CreateReportResponse;
import com.fixflow.write.auth.JwtService;
import com.fixflow.write.error.ApiException;
import com.fixflow.write.image.ImageProperties;
import com.fixflow.write.image.ImageType;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@RestController
public class ReportController {

    static final int MAX_DESCRIPTION_LENGTH = 2000;

    private final ReportService reportService;
    private final long maxImageBytes;

    public ReportController(ReportService reportService, ImageProperties images) {
        this.reportService = reportService;
        this.maxImageBytes = images.maxSize().toBytes();
    }

    /**
     * {@code POST /reports} (multipart: {@code image}, {@code machineId}, {@code description}). Answers
     * {@code 202} with the new report's ID; S2 produces the AI report asynchronously.
     * {@code 400} for a missing or invalid field, {@code 413} for an image over 10 MB, {@code 415} for an
     * image that is not a JPG or PNG.
     */
    @PostMapping(path = "/reports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CompletableFuture<ResponseEntity<CreateReportResponse>> create(
            @RequestPart(name = "image", required = false) MultipartFile image,
            @RequestParam(name = "machineId", required = false) String machineId,
            @RequestParam(name = "description", required = false) String description,
            @AuthenticationPrincipal Jwt jwt) {
        NewReport request = new NewReport(
                userId(jwt), parseMachineId(machineId), checkDescription(description), image, checkImage(image));
        // Checked on the request thread (cheap); saved on the upload pool. The 202 is sent once the rows are
        // committed, so the client can poll S2 for the report straight away.
        return reportService.createAsync(request)
                .thenApply(reportId -> ResponseEntity.status(HttpStatus.ACCEPTED).body(new CreateReportResponse(reportId)));
    }

    private ImageType checkImage(MultipartFile image) {
        if (image == null || image.isEmpty()) {
            throw badRequest("image is required: a JPG or PNG photo of the machine");
        }
        if (image.getSize() > maxImageBytes) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "The image is larger than 10 MB");
        }
        byte[] header;
        try (InputStream in = image.getInputStream()) {
            header = in.readNBytes(ImageType.SIGNATURE_LENGTH);
        } catch (IOException e) {
            throw badRequest("The image could not be read");
        }
        return ImageType.detect(header).orElseThrow(() ->
                new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "The image must be a JPG or PNG"));
    }

    private static UUID parseMachineId(String machineId) {
        if (machineId == null || machineId.isBlank()) {
            throw badRequest("machineId is required");
        }
        try {
            return UUID.fromString(machineId.strip());
        } catch (IllegalArgumentException e) {
            throw badRequest("machineId must be a UUID");
        }
    }

    private static String checkDescription(String description) {
        String text = description == null ? "" : description.strip();
        if (text.isEmpty()) {
            throw badRequest("description is required");
        }
        if (text.length() > MAX_DESCRIPTION_LENGTH) {
            throw badRequest("description must be at most " + MAX_DESCRIPTION_LENGTH + " characters long");
        }
        return text;
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getClaimAsString(JwtService.USER_ID_CLAIM));
    }

    private static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }
}
