package com.fixflow.read.image;

import com.fixflow.read.error.ResourceNotFoundException;
import com.fixflow.read.image.ImageQueryRepository.ImageRecord;
import com.fixflow.read.security.AuthenticatedUser;
import com.fixflow.read.security.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

/**
 * Serves {@code GET /images/{id}} on S2 by streaming files from disk.
 */
@RestController
@RequestMapping("/images")
public class ImageController {

    private static final Logger log = LoggerFactory.getLogger(ImageController.class);

    private final ImageQueryRepository imageQueryRepository;
    private final CurrentUser currentUser;

    public ImageController(ImageQueryRepository imageQueryRepository, CurrentUser currentUser) {
        this.imageQueryRepository = imageQueryRepository;
        this.currentUser = currentUser;
    }

    @GetMapping("/{id}")
    public ResponseEntity<Resource> getImage(
            @PathVariable UUID id,
            JwtAuthenticationToken authentication) {
        AuthenticatedUser user = currentUser.from(authentication);
        Optional<ImageRecord> found = user.isManager()
                ? imageQueryRepository.findById(id)
                : imageQueryRepository.findByIdForUser(id, user.userId());

        ImageRecord record = found.orElseThrow(() -> new ResourceNotFoundException("Image", id));

        Path filePath = Path.of(record.path());
        if (!Files.isRegularFile(filePath) || !Files.isReadable(filePath)) {
            log.warn("Image {} file is missing or unreadable on disk at {}", id, filePath);
            throw new ResourceNotFoundException("Image", id);
        }

        long contentLength;
        try {
            contentLength = Files.size(filePath);
        } catch (IOException ex) {
            log.warn("Unable to read size of image {} at {}", id, filePath, ex);
            throw new ResourceNotFoundException("Image", id);
        }

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(record.contentType()))
                .contentLength(contentLength)
                .body(new FileSystemResource(filePath));
    }
}
