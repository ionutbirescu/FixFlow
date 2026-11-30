package com.fixflow.write.report;

import com.fixflow.write.TestImages;
import com.fixflow.write.error.ApiException;
import com.fixflow.write.image.ImageRepository;
import com.fixflow.write.image.ImageStorage;
import com.fixflow.write.image.ImageType;
import com.fixflow.write.machine.MachineRepository;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** A full upload pool refuses new uploads with 503 instead of queueing them without limit. */
class ReportServicePoolTest {

    @Test
    void aFullPoolAnswers503() throws Exception {
        ThreadPoolTaskExecutor pool = new ThreadPoolTaskExecutor();
        pool.setCorePoolSize(1);
        pool.setMaxPoolSize(1);
        pool.setQueueCapacity(1);
        pool.initialize();
        CountDownLatch release = new CountDownLatch(1);
        try {
            pool.execute(() -> await(release)); // the only thread is busy
            pool.execute(() -> await(release)); // the only queue slot is taken

            ReportService service = new ReportService(mock(MachineRepository.class), mock(ImageRepository.class),
                    mock(ReportRepository.class), mock(ImageStorage.class), mock(TransactionTemplate.class),
                    Clock.systemUTC(), pool, mock(ApplicationEventPublisher.class));
            NewReport report = new NewReport(UUID.randomUUID(), UUID.randomUUID(), "Leak",
                    new MockMultipartFile("image", "a.png", "image/png", TestImages.PNG), ImageType.PNG);

            assertThatThrownBy(() -> service.createAsync(report))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                        assertThat(e.getMessage()).isEqualTo("Too many uploads right now. Try again in a moment.");
                    });
        } finally {
            release.countDown();
            pool.shutdown();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
