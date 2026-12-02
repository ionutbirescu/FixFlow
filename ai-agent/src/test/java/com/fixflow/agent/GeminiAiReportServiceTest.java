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
import java.util.UUID;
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
    void generateThrowsAiReportExceptionWhenTheModelOutputIsNotValidJson() {
        GeminiAiReportService service = serviceWithStubResponse("not json at all");

        assertThatExceptionOfType(AiReportException.class).isThrownBy(() ->
                service.generate(REPORT_ID, imageId, MACHINE_ID, "Oil leak under the press"));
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
