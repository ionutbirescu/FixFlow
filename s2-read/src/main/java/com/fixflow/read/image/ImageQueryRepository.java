package com.fixflow.read.image;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only {@link JdbcClient} queries for {@code images}.
 */
@Repository
public class ImageQueryRepository {

    private final JdbcClient jdbcClient;

    public ImageQueryRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public Optional<ImageRecord> findById(UUID id) {
        String sql = """
                SELECT id, path, content_type, size_bytes
                FROM images
                WHERE id = :id
                """;
        return jdbcClient.sql(sql)
                .param("id", id)
                .query(ImageQueryRepository::mapImageRow)
                .optional();
    }

    public Optional<ImageRecord> findByIdForUser(UUID id, UUID userId) {
        String sql = """
                SELECT i.id, i.path, i.content_type, i.size_bytes
                FROM images i
                JOIN reports r ON r.image_id = i.id
                WHERE i.id = :id AND r.user_id = :userId
                """;
        return jdbcClient.sql(sql)
                .param("id", id)
                .param("userId", userId)
                .query(ImageQueryRepository::mapImageRow)
                .optional();
    }

    private static ImageRecord mapImageRow(ResultSet rs, int rowNum) throws SQLException {
        return new ImageRecord(
                rs.getObject("id", UUID.class),
                rs.getString("path"),
                rs.getString("content_type"),
                rs.getLong("size_bytes")
        );
    }

    public record ImageRecord(UUID id, String path, String contentType, long sizeBytes) {
    }
}
