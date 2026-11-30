package com.fixflow.write.report;

import com.fixflow.write.image.ImageType;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

/** A {@code POST /reports} request that passed validation. */
public record NewReport(UUID userId, UUID machineId, String description, MultipartFile image, ImageType imageType) {
}
