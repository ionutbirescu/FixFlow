package com.fixflow.write.logging;

import com.fixflow.write.TestImages;
import com.fixflow.write.TestTokens;
import com.fixflow.write.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** One log line per request, with the request ID, also for uploads that finish on the upload pool. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class RequestLoggingOverHttpTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestTokens tokens;

    @Test
    void logsTheRequestWithItsIdAndEchoesTheId(CapturedOutput output) {
        ResponseEntity<String> response = client().post().uri("/auth/login")
                .header(RequestLoggingFilter.HEADER, "demo-login-1")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"username\":\"tech1\",\"password\":\"wrong\"}")
                .retrieve().onStatus(status -> true, (req, resp) -> { }).toEntity(String.class);

        assertThat(response.getHeaders().getFirst(RequestLoggingFilter.HEADER)).isEqualTo("demo-login-1");
        awaitLine(output, "[demo-login-1]", "POST /auth/login -> 401");
    }

    @Test
    void anInvalidIdIsReplaced() {
        ResponseEntity<String> response = client().post().uri("/auth/login")
                .header(RequestLoggingFilter.HEADER, "bad id with spaces")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{}")
                .retrieve().onStatus(status -> true, (req, resp) -> { }).toEntity(String.class);

        assertThat(response.getHeaders().getFirst(RequestLoggingFilter.HEADER)).matches("[0-9a-f]{8}");
    }

    @Test
    void logsAnUploadWithItsFinalStatusAndKeepsTheIdOnTheUploadThread(CapturedOutput output) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("image", new ByteArrayResource(TestImages.PNG) {
            @Override
            public String getFilename() {
                return "photo.png";
            }
        });
        form.add("machineId", "00000000-0000-4000-8000-000000000101");
        form.add("description", "Loose belt");

        ResponseEntity<String> response = client().post().uri("/reports")
                .header(HttpHeaders.AUTHORIZATION, tokens.technician())
                .header(RequestLoggingFilter.HEADER, "demo-upload-1")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .retrieve().toEntity(String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(202);
        awaitLine(output, "[demo-upload-1]", "POST /reports -> 202");
        // ReportService's line, written on an upload- thread, carries the same request ID
        awaitLine(output, "[demo-upload-1]", "created by user");
    }

    private RestClient client() {
        return RestClient.create("http://localhost:" + port);
    }

    /** The async request is logged when it completes, just after the client got its response. */
    private static void awaitLine(CapturedOutput output, String... parts) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(5));
        while (Instant.now().isBefore(deadline)) {
            if (output.getOut().lines().anyMatch(line -> containsAll(line, parts))) {
                return;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        assertThat(output.getOut()).as("a log line with %s", String.join(" and ", parts)).contains(String.join(" ", parts));
    }

    private static boolean containsAll(String line, String... parts) {
        for (String part : parts) {
            if (!line.contains(part)) {
                return false;
            }
        }
        return true;
    }
}
