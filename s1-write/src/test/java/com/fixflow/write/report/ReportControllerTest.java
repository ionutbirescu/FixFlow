package com.fixflow.write.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fixflow.contracts.model.ReportStatus;
import com.fixflow.write.TestImages;
import com.fixflow.write.TestTokens;
import com.fixflow.write.TestcontainersConfiguration;
import com.fixflow.write.image.ImageEntity;
import com.fixflow.write.image.ImageRepository;
import com.fixflow.write.image.ImageStorage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultHandler;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code POST /reports}: validation, the saved file and the {@code images} + {@code reports} rows. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ReportControllerTest {

    static final String CNC_LATHE = "00000000-0000-4000-8000-000000000101";
    static final UUID TECH1 = UUID.fromString("00000000-0000-4000-8000-000000000001");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestTokens tokens;

    @Autowired
    private ReportRepository reports;

    @Autowired
    private ImageRepository images;

    @Autowired
    private ImageStorage storage;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void savesThePhotoAndAPendingReportAndAnswers202() throws Exception {
        String body = send(upload(image("leak.png", "image/png", TestImages.PNG), CNC_LATHE, "  Oil leak under the press  "))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.reportId").isString())
                .andReturn().getResponse().getContentAsString();
        UUID reportId = UUID.fromString(objectMapper.readTree(body).get("reportId").asText());

        ReportEntity report = reports.findById(reportId).orElseThrow();
        assertThat(report.getStatus()).isEqualTo(ReportStatus.PENDING);
        assertThat(report.getUserId()).isEqualTo(TECH1);
        assertThat(report.getMachineId()).hasToString(CNC_LATHE);
        assertThat(report.getDescription()).isEqualTo("Oil leak under the press");
        assertThat(report.getCompletedAt()).isNull();

        ImageEntity image = images.findById(report.getImageId()).orElseThrow();
        assertThat(image.getContentType()).isEqualTo("image/png");
        assertThat(image.getSizeBytes()).isEqualTo(TestImages.PNG.length);
        Path file = Path.of(image.getPath());
        assertThat(file.getParent()).isEqualTo(storage.dir());
        assertThat(file.getFileName()).hasToString(image.getId() + ".png");
        assertThat(Files.readAllBytes(file)).isEqualTo(TestImages.PNG);
    }

    @Test
    void acceptsAJpegAndSavesItAsJpg() throws Exception {
        String body = send(upload(image("photo.jpeg", "image/jpeg", TestImages.JPEG), CNC_LATHE, "Loose belt"))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID reportId = UUID.fromString(objectMapper.readTree(body).get("reportId").asText());

        ImageEntity image = images.findById(reports.findById(reportId).orElseThrow().getImageId()).orElseThrow();
        assertThat(image.getContentType()).isEqualTo("image/jpeg");
        assertThat(image.getPath()).endsWith(image.getId() + ".jpg");
    }

    @Test
    void aManagerCanUploadToo() throws Exception {
        send(upload(image("a.png", "image/png", TestImages.PNG), CNC_LATHE, "Noise").header(HttpHeaders.AUTHORIZATION, tokens.manager()))
                .andExpect(status().isAccepted());
    }

    @Test
    void refusesAGifWith415() throws Exception {
        long before = reports.count();
        send(upload(image("anim.gif", "image/gif", TestImages.GIF), CNC_LATHE, "Leak"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.message").value("The image must be a JPG or PNG"));
        assertThat(reports.count()).isEqualTo(before);
    }

    @Test
    void readsTheFormatFromTheBytesNotTheName() throws Exception {
        send(upload(image("notes.png", "image/png", "just some text".getBytes()), CNC_LATHE, "Leak"))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void refusesAnImageOver10MbWith413() throws Exception {
        send(upload(image("big.png", "image/png", TestImages.png(10 * 1024 * 1024 + 1)), CNC_LATHE, "Leak"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.message").value("The image is larger than 10 MB"));
    }

    @Test
    void acceptsAnImageOfExactly10Mb() throws Exception {
        send(upload(image("big.png", "image/png", TestImages.png(10 * 1024 * 1024)), CNC_LATHE, "Leak"))
                .andExpect(status().isAccepted());
    }

    @Test
    void aMissingOrEmptyImageIs400() throws Exception {
        send(upload(null, CNC_LATHE, "Leak"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("image is required: a JPG or PNG photo of the machine"));
        send(upload(image("empty.png", "image/png", new byte[0]), CNC_LATHE, "Leak"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aMissingInvalidOrUnknownMachineIs400() throws Exception {
        send(upload(image("a.png", "image/png", TestImages.PNG), null, "Leak"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("machineId is required"));
        send(upload(image("a.png", "image/png", TestImages.PNG), "not-a-uuid", "Leak"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("machineId must be a UUID"));
        String unknown = UUID.randomUUID().toString();
        send(upload(image("a.png", "image/png", TestImages.PNG), unknown, "Leak"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Machine " + unknown + " not found"));
    }

    @Test
    void aBlankOrTooLongDescriptionIs400() throws Exception {
        send(upload(image("a.png", "image/png", TestImages.PNG), CNC_LATHE, "   "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("description is required"));
        send(upload(image("a.png", "image/png", TestImages.PNG), CNC_LATHE, "x".repeat(2001)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void withoutATokenItIs401() throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/reports");
        request.file(image("a.png", "image/png", TestImages.PNG)).param("machineId", CNC_LATHE).param("description", "Leak");
        mvc.perform(request).andExpect(status().isUnauthorized());
    }

    /** Performs the request and, when the controller went async (the upload pool), the second dispatch too. */
    private ResultActions send(RequestBuilder request) throws Exception {
        MvcResult result = mvc.perform(request).andReturn();
        if (result.getRequest().isAsyncStarted()) {
            return mvc.perform(asyncDispatch(result));
        }
        return new ResultActions() {
            @Override
            public ResultActions andExpect(ResultMatcher matcher) throws Exception {
                matcher.match(result);
                return this;
            }

            @Override
            public ResultActions andDo(ResultHandler handler) throws Exception {
                handler.handle(result);
                return this;
            }

            @Override
            public MvcResult andReturn() {
                return result;
            }
        };
    }

    private MockMultipartHttpServletRequestBuilder upload(MockMultipartFile image, String machineId, String description) {
        MockMultipartHttpServletRequestBuilder request = multipart("/reports");
        if (image != null) {
            request.file(image);
        }
        if (machineId != null) {
            request.param("machineId", machineId);
        }
        if (description != null) {
            request.param("description", description);
        }
        request.header(HttpHeaders.AUTHORIZATION, tokens.technician());
        return request;
    }

    private static MockMultipartFile image(String filename, String contentType, byte[] bytes) {
        return new MockMultipartFile("image", filename, contentType, bytes);
    }
}
