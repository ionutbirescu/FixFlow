package com.fixflow.agent;

import com.fixflow.contracts.ai.AiReportException;
import com.fixflow.contracts.ai.AiReportResult;
import com.fixflow.contracts.model.Severity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.client.ChatClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class GeminiAiReportServiceTest {

    private static final UUID REPORT_ID = UUID.randomUUID();
    private static final UUID MACHINE_ID = UUID.randomUUID();

    @TempDir
    private Path imagesDir;

    private UUID imageId;

    @BeforeEach
    void writeTestImage() throws IOException {
        imageId = UUID.randomUUID();
        Files.write(imagesDir.resolve(imageId + ".jpg"), new byte[]{1, 2, 3, 4});
    }

    @Test
    void generateReturnsTheModelsReportWithTheKnownImageId() {
        String json = """
                {
                  "report": "Visible oil leak near the main cylinder seal",
                  "severity": "HIGH",
                  "recommendations": ["Schedule a seal replacement", "Reduce load until repaired"],
                  "nextServiceDate": "2026-12-10"
                }
                """;
        GeminiAiReportService service = serviceWithStubResponse(json);

        AiReportResult result = service.generate(REPORT_ID, imageId, MACHINE_ID, "Oil leak under the press");

        assertThat(result.idImage()).isEqualTo(imageId);
        assertThat(result.report()).isEqualTo("Visible oil leak near the main cylinder seal");
        assertThat(result.severity()).isEqualTo(Severity.HIGH);
        assertThat(result.recommendations()).containsExactly(
                "Schedule a seal replacement", "Reduce load until repaired");
        assertThat(result.nextServiceDate()).isEqualTo("2026-12-10");
    }

    @Test
    void generateThrowsAiReportExceptionAfterRetryingOnceWhenTheModelOutputIsNeverValidJson() {
        AtomicInteger callCount = new AtomicInteger();
        StubChatModel stubChatModel = new StubChatModel(prompt -> {
            callCount.incrementAndGet();
            return "not json at all";
        });
        GeminiAiReportService service = new GeminiAiReportService(ChatClient.builder(stubChatModel).build(), imagesDir.toString());

        assertThatExceptionOfType(AiReportException.class).isThrownBy(() ->
                service.generate(REPORT_ID, imageId, MACHINE_ID, "Oil leak under the press"));
        assertThat(callCount.get()).isEqualTo(2);
    }

    @Test
    void generateSucceedsOnTheRetryAfterAFirstMalformedResponse() {
        AtomicInteger callCount = new AtomicInteger();
        StubChatModel stubChatModel = new StubChatModel(prompt -> {
            if (callCount.incrementAndGet() == 1) {
                return "not json at all";
            }
            return """
                    {
                      "report": "Valid on the second try",
                      "severity": "MEDIUM",
                      "recommendations": ["Keep monitoring"],
                      "nextServiceDate": "2026-12-15"
                    }
                    """;
        });
        GeminiAiReportService service = new GeminiAiReportService(ChatClient.builder(stubChatModel).build(), imagesDir.toString());

        AiReportResult result = service.generate(REPORT_ID, imageId, MACHINE_ID, "Oil leak under the press");

        assertThat(callCount.get()).isEqualTo(2);
        assertThat(result.report()).isEqualTo("Valid on the second try");
        assertThat(result.severity()).isEqualTo(Severity.MEDIUM);
    }

    @Test
    void generateThrowsAiReportExceptionWhenTheImageFileIsMissing() {
        GeminiAiReportService service = serviceWithStubResponse("{}");

        assertThatExceptionOfType(AiReportException.class).isThrownBy(() ->
                service.generate(REPORT_ID, UUID.randomUUID(), MACHINE_ID, "Oil leak under the press"));
    }

    @Test
    void generateRendersTheExternalPromptTemplateWithDescriptionAndFormatInstructions() {
        AtomicReference<String> capturedPromptText = new AtomicReference<>();
        StubChatModel stubChatModel = new StubChatModel(prompt -> {
            capturedPromptText.set(prompt.getInstructions().get(0).getText());
            return """
                    {
                      "report": "ok",
                      "severity": "LOW",
                      "recommendations": [],
                      "nextServiceDate": "2026-12-20"
                    }
                    """;
        });
        GeminiAiReportService service = new GeminiAiReportService(ChatClient.builder(stubChatModel).build(), imagesDir.toString());

        service.generate(REPORT_ID, imageId, MACHINE_ID, "Strange noise from the motor");

        assertThat(capturedPromptText.get()).contains("Strange noise from the motor");
        assertThat(capturedPromptText.get()).contains("nextServiceDate");
    }

    @Test
    void generateEscalatesSeverityAndPullsInTheEarlierScheduledDateWhenOverdue() {
        String json = """
                {
                  "report": "Minor wear visible",
                  "severity": "LOW",
                  "recommendations": ["Continue regular maintenance"],
                  "nextServiceDate": "2027-03-01"
                }
                """;
        GeminiAiReportService.ScheduleInfo overdueSchedule =
                new GeminiAiReportService.ScheduleInfo(LocalDate.of(2026, 11, 1), -10);
        GeminiAiReportService service = new GeminiAiReportService(
                ChatClient.builder(new StubChatModel(json)).build(),
                machineId -> Optional.of(overdueSchedule),
                imagesDir.toString());

        AiReportResult result = service.generate(REPORT_ID, imageId, MACHINE_ID, "Some wear");

        assertThat(result.severity()).isEqualTo(Severity.MEDIUM);
        assertThat(result.nextServiceDate()).isEqualTo(LocalDate.of(2026, 11, 1));
    }

    @Test
    void generateKeepsTheAiSeverityAndSoonerDateWhenNotOverdue() {
        String json = """
                {
                  "report": "Cracked housing",
                  "severity": "HIGH",
                  "recommendations": ["Schedule repair within the week"],
                  "nextServiceDate": "2026-12-05"
                }
                """;
        GeminiAiReportService.ScheduleInfo upcomingSchedule =
                new GeminiAiReportService.ScheduleInfo(LocalDate.of(2027, 1, 1), 60);
        GeminiAiReportService service = new GeminiAiReportService(
                ChatClient.builder(new StubChatModel(json)).build(),
                machineId -> Optional.of(upcomingSchedule),
                imagesDir.toString());

        AiReportResult result = service.generate(REPORT_ID, imageId, MACHINE_ID, "Cracked housing");

        assertThat(result.severity()).isEqualTo(Severity.HIGH);
        assertThat(result.nextServiceDate()).isEqualTo(LocalDate.of(2026, 12, 5));
    }

    @Test
    void escalateSeverityIfOverdueBumpsLowAndMediumButLeavesHighAndCriticalAlone() {
        assertThat(GeminiAiReportService.escalateSeverityIfOverdue(Severity.LOW, -1)).isEqualTo(Severity.MEDIUM);
        assertThat(GeminiAiReportService.escalateSeverityIfOverdue(Severity.MEDIUM, -1)).isEqualTo(Severity.HIGH);
        assertThat(GeminiAiReportService.escalateSeverityIfOverdue(Severity.HIGH, -1)).isEqualTo(Severity.HIGH);
        assertThat(GeminiAiReportService.escalateSeverityIfOverdue(Severity.CRITICAL, -1)).isEqualTo(Severity.CRITICAL);
    }

    @Test
    void escalateSeverityIfOverdueLeavesSeverityAloneWhenNotOverdue() {
        assertThat(GeminiAiReportService.escalateSeverityIfOverdue(Severity.LOW, 0)).isEqualTo(Severity.LOW);
        assertThat(GeminiAiReportService.escalateSeverityIfOverdue(Severity.LOW, 5)).isEqualTo(Severity.LOW);
    }

    @Test
    void earlierOfReturnsWhicheverDateComesFirst() {
        LocalDate sooner = LocalDate.of(2026, 1, 1);
        LocalDate later = LocalDate.of(2026, 6, 1);
        assertThat(GeminiAiReportService.earlierOf(sooner, later)).isEqualTo(sooner);
        assertThat(GeminiAiReportService.earlierOf(later, sooner)).isEqualTo(sooner);
    }

    @Test
    void constructorRejectsABlankApiKey() {
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() ->
                new GeminiAiReportService(" ", "gemini-2.0-flash", "http://localhost:8090", imagesDir.toString()));
    }

    @Test
    @Timeout(15)
    void constructorFailsClearlyWhenTheMcpServerIsUnreachable() {
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() ->
                        new GeminiAiReportService("test-api-key", "gemini-2.0-flash", "http://localhost:1", imagesDir.toString()))
                .withMessageContaining("http://localhost:1");
    }

    private GeminiAiReportService serviceWithStubResponse(String response) {
        StubChatModel stubChatModel = new StubChatModel(response);
        return new GeminiAiReportService(ChatClient.builder(stubChatModel).build(), imagesDir.toString());
    }
}
