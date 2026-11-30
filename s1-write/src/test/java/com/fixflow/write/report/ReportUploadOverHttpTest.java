package com.fixflow.write.report;

import com.fixflow.write.TestImages;
import com.fixflow.write.TestTokens;
import com.fixflow.write.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code POST /reports} through the real Tomcat, which parses the multipart body (MockMvc doesn't): the
 * container's 10 MB limit must also answer 413 with the standard error JSON.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReportUploadOverHttpTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestTokens tokens;

    @Test
    void uploadsAPhoto() {
        ResponseEntity<String> response = post(TestImages.PNG);
        assertThat(response.getStatusCode().value()).isEqualTo(202);
        assertThat(response.getBody()).contains("\"reportId\"");
    }

    @Test
    void theContainerLimitAnswers413WithTheErrorJson() {
        ResponseEntity<String> response = post(TestImages.png(10 * 1024 * 1024 + 100));
        assertThat(response.getStatusCode().value()).isEqualTo(413);
        assertThat(response.getBody()).contains("\"message\":\"The image is larger than 10 MB\"");
    }

    private ResponseEntity<String> post(byte[] image) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("image", new ByteArrayResource(image) {
            @Override
            public String getFilename() {
                return "photo.png";
            }
        });
        form.add("machineId", ReportControllerTest.CNC_LATHE);
        form.add("description", "Oil leak");
        return RestClient.create("http://localhost:" + port).post().uri("/reports")
                .header(HttpHeaders.AUTHORIZATION, tokens.technician())
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .retrieve()
                .onStatus(status -> true, (request, resp) -> { })
                .toEntity(String.class);
    }
}
