package com.fixflow.write.report;

import com.fixflow.write.TestImages;
import com.fixflow.write.TestcontainersConfiguration;
import com.fixflow.write.config.UploadExecutorConfig;
import com.fixflow.write.image.ImageRepository;
import com.fixflow.write.image.ImageStorage;
import com.fixflow.write.image.ImageType;
import com.fixflow.contracts.event.KafkaTopics;
import com.fixflow.contracts.event.ReportCreatedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

/** How {@link ReportService} saves an upload: on the upload pool, both rows or neither, then the Kafka event. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ReportPersistenceTest {

    private static final UUID TECH1 = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID CNC_LATHE = UUID.fromString(ReportControllerTest.CNC_LATHE);

    @Autowired
    private ReportService reportService;

    @Autowired
    private ImageRepository images;

    @MockitoSpyBean
    private ReportRepository reports;

    @MockitoSpyBean
    private ImageStorage storage;

    @SuppressWarnings("rawtypes") // the auto-configured bean is a KafkaTemplate<?, ?>
    @MockitoSpyBean
    private KafkaTemplate kafka;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    @Qualifier(UploadExecutorConfig.UPLOAD_EXECUTOR)
    private ThreadPoolTaskExecutor uploadExecutor;

    @Test
    void thePoolHasCore4Max8AndAQueueOf50() {
        assertThat(uploadExecutor.getCorePoolSize()).isEqualTo(4);
        assertThat(uploadExecutor.getMaxPoolSize()).isEqualTo(8);
        assertThat(uploadExecutor.getQueueCapacity()).isEqualTo(50);
    }

    @Test
    void savesOnAnUploadThread() throws Exception {
        AtomicReference<String> thread = new AtomicReference<>();
        doAnswer(invocation -> {
            thread.set(Thread.currentThread().getName());
            return invocation.callRealMethod();
        }).when(storage).save(any(), any(), any());
        try {
            UUID reportId = reportService.createAsync(newReport()).get(10, TimeUnit.SECONDS);
            assertThat(reports.findById(reportId)).isPresent();
            assertThat(thread.get()).startsWith("upload-");
        } finally {
            reset(storage);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void whenTheReportInsertFailsTheImageRowIsRolledBackAndTheFileDeleted() throws Exception {
        long imagesBefore = images.count();
        long reportsBefore = reports.count();
        AtomicReference<Path> savedFile = new AtomicReference<>();
        doAnswer(invocation -> {
            Path file = (Path) invocation.callRealMethod();
            savedFile.set(file);
            return file;
        }).when(storage).save(any(), any(), any());
        doThrow(new IllegalStateException("database down")).when(reports).save(any());
        try {
            assertThatThrownBy(() -> reportService.create(newReport())).hasMessage("database down");
        } finally {
            reset(reports, storage);
        }
        // The file was written, then deleted when the transaction failed
        assertThat(savedFile.get()).isNotNull().doesNotExist();
        assertThat(images.count()).isEqualTo(imagesBefore);
        assertThat(reports.count()).isEqualTo(reportsBefore);
        // Rolled back, so nothing goes to Kafka
        verify(kafka, never()).send(anyString(), anyString(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishesReportCreatedOnlyAfterTheCommit() {
        AtomicBoolean rowVisibleWhenSent = new AtomicBoolean();
        doAnswer(invocation -> {
            UUID reportId = UUID.fromString(invocation.getArgument(1));
            // Another connection already sees the report: the transaction has committed
            rowVisibleWhenSent.set(jdbc.queryForObject("SELECT count(*) FROM reports WHERE id = ?", Long.class, reportId) == 1);
            return invocation.callRealMethod();
        }).when(kafka).send(anyString(), anyString(), any());
        try {
            UUID reportId = reportService.create(newReport());
            verify(kafka).send(eq(KafkaTopics.REPORT_CREATED), eq(reportId.toString()), any(ReportCreatedEvent.class));
            assertThat(rowVisibleWhenSent).isTrue();
        } finally {
            reset(kafka);
        }
    }

    private static NewReport newReport() {
        return new NewReport(TECH1, CNC_LATHE, "Leak",
                new MockMultipartFile("image", "a.png", "image/png", TestImages.PNG), ImageType.PNG);
    }
}
