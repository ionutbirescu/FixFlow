package com.fixflow.agent;

import com.fixflow.contracts.ai.AiReportResult;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "FIXFLOW_LIVE_GEMINI_TEST", matches = "true")
class GeminiAiReportServiceLiveTest {

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource({
            "machine-01.jpg, Dark oil stain pooling under the headstock,          00000000-0000-4000-8000-000000000101",
            "machine-02.jpg, Oil leak trail running down the frame,               00000000-0000-4000-8000-000000000102",
            "machine-03.jpg, Worn drive roller bearing slightly loose,            00000000-0000-4000-8000-000000000103",
            "machine-04.jpg, Rust forming along the tank seam,                    00000000-0000-4000-8000-000000000104",
            "machine-05.jpg, Scorch marks near the torch mount,                   00000000-0000-4000-8000-000000000105",
            "machine-06.jpg, Small spark visible near the chuck,                  00000000-0000-4000-8000-000000000101",
            "machine-07.jpg, Minor oil seepage same spot as last time,             00000000-0000-4000-8000-000000000102",
            "machine-08.jpg, Belt edge shows light fraying,                       00000000-0000-4000-8000-000000000103",
            "machine-09.jpg, Loud vibration and rattling noise on startup,        00000000-0000-4000-8000-000000000104",
            "machine-10.jpg, Everything looks clean routine check,                00000000-0000-4000-8000-000000000105"
    })
    void generateProducesAReportForASampleImage(
            String sampleImage, String description, String machineId, @TempDir Path imagesDir) throws IOException {
        UUID imageId = UUID.randomUUID();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("sample-images/" + sampleImage)) {
            Files.copy(in, imagesDir.resolve(imageId + ".jpg"));
        }

        GeminiAiReportService service = new GeminiAiReportService(
                System.getenv("GEMINI_API_KEY"),
                System.getenv().getOrDefault("FIXFLOW_GEMINI_MODEL", "gemini-2.0-flash"),
                System.getenv().getOrDefault("FIXFLOW_MCP_URL", "http://localhost:8090"),
                imagesDir.toString());

        AiReportResult result = service.generate(
                UUID.randomUUID(), imageId, UUID.fromString(machineId), description);

        assertThat(result.idImage()).isEqualTo(imageId);
        assertThat(result.report()).isNotBlank();
        assertThat(result.severity()).isNotNull();
        assertThat(result.recommendations()).isNotNull();
        assertThat(result.nextServiceDate()).isNotNull();
    }
}
