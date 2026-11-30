package com.fixflow.write.webhook;

import com.fixflow.contracts.model.ReportStatus;
import com.fixflow.contracts.webhook.ReportReadyWebhook;
import com.fixflow.write.TestImages;
import com.fixflow.write.TestTokens;
import com.fixflow.write.TestcontainersConfiguration;
import com.fixflow.write.image.ImageType;
import com.fixflow.write.report.NewReport;
import com.fixflow.write.report.ReportEntity;
import com.fixflow.write.report.ReportRepository;
import com.fixflow.write.report.ReportService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code POST /internal/report-ready}: S2 tells S1 that a report is DONE or FAILED. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ReportReadyWebhookTest {

    private static final String SECRET = "test-webhook-secret";
    private static final UUID TECH1 = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID CNC_LATHE = UUID.fromString("00000000-0000-4000-8000-000000000101");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ReportService reportService;

    @Autowired
    private ReportRepository reports;

    @Autowired
    private TestTokens tokens;

    @Test
    void doneSetsTheStatusAndCompletedAt() throws Exception {
        UUID reportId = newReport();

        mvc.perform(webhook(SECRET, "{\"reportId\":\"" + reportId + "\",\"status\":\"DONE\"}"))
                .andExpect(status().isNoContent());

        ReportEntity report = reports.findById(reportId).orElseThrow();
        assertThat(report.getStatus()).isEqualTo(ReportStatus.DONE);
        assertThat(report.getCompletedAt()).isAfterOrEqualTo(report.getCreatedAt());
        assertThat(report.getError()).isNull();
    }

    @Test
    void failedAlsoStoresTheError() throws Exception {
        UUID reportId = newReport();

        mvc.perform(webhook(SECRET, "{\"reportId\":\"" + reportId + "\",\"status\":\"FAILED\",\"error\":\"Gemini timed out\"}"))
                .andExpect(status().isNoContent());

        ReportEntity report = reports.findById(reportId).orElseThrow();
        assertThat(report.getStatus()).isEqualTo(ReportStatus.FAILED);
        assertThat(report.getError()).isEqualTo("Gemini timed out");
        assertThat(report.getCompletedAt()).isNotNull();
    }

    @Test
    void failedWithoutAnErrorGetsAGenericOne() throws Exception {
        UUID reportId = newReport();
        mvc.perform(webhook(SECRET, "{\"reportId\":\"" + reportId + "\",\"status\":\"FAILED\"}"))
                .andExpect(status().isNoContent());
        assertThat(reports.findById(reportId).orElseThrow().getError()).isEqualTo("The AI could not produce a report");
    }

    @Test
    void doneIgnoresAnError() throws Exception {
        UUID reportId = newReport();
        mvc.perform(webhook(SECRET, "{\"reportId\":\"" + reportId + "\",\"status\":\"DONE\",\"error\":\"oops\"}"))
                .andExpect(status().isNoContent());
        assertThat(reports.findById(reportId).orElseThrow().getError()).isNull();
    }

    @Test
    void aRetryIsAcceptedAndTheFirstResultStays() throws Exception {
        UUID reportId = newReport();
        mvc.perform(webhook(SECRET, "{\"reportId\":\"" + reportId + "\",\"status\":\"DONE\"}"))
                .andExpect(status().isNoContent());
        var completedAt = reports.findById(reportId).orElseThrow().getCompletedAt();

        mvc.perform(webhook(SECRET, "{\"reportId\":\"" + reportId + "\",\"status\":\"DONE\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(webhook(SECRET, "{\"reportId\":\"" + reportId + "\",\"status\":\"FAILED\",\"error\":\"late\"}"))
                .andExpect(status().isNoContent());

        ReportEntity report = reports.findById(reportId).orElseThrow();
        assertThat(report.getStatus()).isEqualTo(ReportStatus.DONE);
        assertThat(report.getCompletedAt()).isEqualTo(completedAt);
        assertThat(report.getError()).isNull();
    }

    @Test
    void concurrentCallsChangeTheReportOnlyOnce() throws Exception {
        UUID reportId = newReport();
        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String status = i % 2 == 0 ? "DONE" : "FAILED";
            calls.add(() -> mvc.perform(webhook(SECRET, "{\"reportId\":\"" + reportId + "\",\"status\":\"" + status + "\"}"))
                    .andReturn().getResponse().getStatus());
        }
        ExecutorService pool = Executors.newFixedThreadPool(10);
        try {
            for (Future<Integer> result : pool.invokeAll(calls)) {
                assertThat(result.get()).isEqualTo(204);
            }
        } finally {
            pool.shutdownNow();
        }
        ReportEntity report = reports.findById(reportId).orElseThrow();
        assertThat(report.getStatus()).isIn(ReportStatus.DONE, ReportStatus.FAILED);
        assertThat(report.getError() == null).isEqualTo(report.getStatus() == ReportStatus.DONE);
    }

    @Test
    void aWrongOrMissingSecretIs401() throws Exception {
        UUID reportId = newReport();
        String body = "{\"reportId\":\"" + reportId + "\",\"status\":\"DONE\"}";

        mvc.perform(webhook("wrong", body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Missing or wrong X-Webhook-Secret"));
        mvc.perform(webhook(null, body)).andExpect(status().isUnauthorized());
        // A user's JWT is not enough either
        mvc.perform(webhook(null, body).header(HttpHeaders.AUTHORIZATION, tokens.manager()))
                .andExpect(status().isUnauthorized());

        assertThat(reports.findById(reportId).orElseThrow().getStatus()).isEqualTo(ReportStatus.PENDING);
    }

    @Test
    void anUnknownReportIs404() throws Exception {
        UUID unknown = UUID.randomUUID();
        mvc.perform(webhook(SECRET, "{\"reportId\":\"" + unknown + "\",\"status\":\"DONE\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Report " + unknown + " not found"));
    }

    @Test
    void pendingOrMissingFieldsAre400() throws Exception {
        UUID reportId = newReport();
        mvc.perform(webhook(SECRET, "{\"reportId\":\"" + reportId + "\",\"status\":\"PENDING\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("status must be DONE or FAILED"));
        mvc.perform(webhook(SECRET, "{\"reportId\":\"" + reportId + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(webhook(SECRET, "{\"reportId\":\"" + reportId + "\",\"status\":\"MAYBE\"}"))
                .andExpect(status().isBadRequest());
    }

    private UUID newReport() {
        return reportService.create(new NewReport(TECH1, CNC_LATHE, "Leak",
                new MockMultipartFile("image", "a.png", "image/png", TestImages.PNG), ImageType.PNG));
    }

    private static MockHttpServletRequestBuilder webhook(String secret, String body) {
        MockHttpServletRequestBuilder request = post(ReportReadyWebhook.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (secret != null) {
            request.header(ReportReadyWebhook.SECRET_HEADER, secret);
        }
        return request;
    }
}
