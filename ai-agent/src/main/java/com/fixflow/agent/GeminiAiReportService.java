package com.fixflow.agent;

import com.fixflow.contracts.ai.AiReportException;
import com.fixflow.contracts.ai.AiReportResult;
import com.fixflow.contracts.ai.AiReportService;
import com.fixflow.contracts.model.Severity;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
@Profile("gemini")
public class GeminiAiReportService implements AiReportService {

    private final ChatClient chatClient;
    private final Path imagesDir;

    public GeminiAiReportService(ChatClient.Builder chatClientBuilder,
                                  @Value("${fixflow.images.dir:/data/images}") String imagesDir) {
        this.chatClient = chatClientBuilder.build();
        this.imagesDir = Path.of(imagesDir);
    }

    @Override
    public AiReportResult generate(UUID reportId, UUID imageId, UUID machineId, String description) {
        ImageFile imageFile = readImage(imageId);
        try {
            GeneratedReport generated = chatClient.prompt()
                    .user(u -> u.text("""
                            You inspect industrial machines from a photo and the technician's own description,
                            then write a short maintenance report.

                            Technician's description: %s

                            Assess the severity of the issue, describe what you observe in the photo, list the
                            recommended actions, and suggest the next service date.
                            """.formatted(description))
                            .media(imageFile.mimeType(), imageFile.resource()))
                    .call()
                    .entity(GeneratedReport.class);

            if (generated == null) {
                throw new AiReportException("Gemini returned no report for report " + reportId);
            }

            return new AiReportResult(
                    imageId,
                    generated.report(),
                    generated.severity(),
                    generated.recommendations(),
                    generated.nextServiceDate());
        } catch (AiReportException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new AiReportException("Gemini failed to generate a report for report " + reportId, e);
        }
    }

    private ImageFile readImage(UUID imageId) {
        for (String extension : List.of("jpg", "png")) {
            Path candidate = imagesDir.resolve(imageId + "." + extension);
            if (Files.isRegularFile(candidate)) {
                try {
                    byte[] data = Files.readAllBytes(candidate);
                    MimeType mimeType = extension.equals("png") ? MimeTypeUtils.IMAGE_PNG : MimeTypeUtils.IMAGE_JPEG;
                    return new ImageFile(mimeType, new ByteArrayResource(data));
                } catch (IOException e) {
                    throw new AiReportException("Failed to read image " + imageId + " from " + candidate, e);
                }
            }
        }
        throw new AiReportException("Image " + imageId + " not found under " + imagesDir);
    }

    private record ImageFile(MimeType mimeType, Resource resource) {
    }

    private record GeneratedReport(
            String report,
            Severity severity,
            List<String> recommendations,
            LocalDate nextServiceDate) {
    }
}
