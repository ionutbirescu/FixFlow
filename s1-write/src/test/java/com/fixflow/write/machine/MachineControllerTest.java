package com.fixflow.write.machine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fixflow.write.TestImages;
import com.fixflow.write.TestTokens;
import com.fixflow.write.TestcontainersConfiguration;
import com.fixflow.write.image.ImageType;
import com.fixflow.write.report.NewReport;
import com.fixflow.write.report.ReportService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code POST/PUT/DELETE /machines} (MANAGER only). */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class MachineControllerTest {

    private static final String DRILL = """
            {"name":"Drill Press 06","model":"Bosch PBD 40","location":"Hall C","installedAt":"2025-02-03","serviceIntervalDays":120}
            """;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private TestTokens tokens;

    @Autowired
    private MachineRepository machines;

    @Autowired
    private ReportService reportService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void aManagerAddsAMachine() throws Exception {
        UUID id = create(DRILL);

        MachineEntity saved = machines.findById(id).orElseThrow();
        assertThat(saved.getName()).isEqualTo("Drill Press 06");
        assertThat(saved.getModel()).isEqualTo("Bosch PBD 40");
        assertThat(saved.getLocation()).isEqualTo("Hall C");
        assertThat(saved.getInstalledAt()).isEqualTo(LocalDate.of(2025, 2, 3));
        assertThat(saved.getServiceIntervalDays()).isEqualTo(120);
    }

    @Test
    void theResponseIsTheMachineDto() throws Exception {
        mvc.perform(post("/machines").header(HttpHeaders.AUTHORIZATION, tokens.manager())
                        .contentType(MediaType.APPLICATION_JSON).content(DRILL))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.name").value("Drill Press 06"))
                .andExpect(jsonPath("$.installedAt").value("2025-02-03"))
                .andExpect(jsonPath("$.serviceIntervalDays").value(120));
    }

    @Test
    void aManagerEditsAMachine() throws Exception {
        UUID id = create(DRILL);

        mvc.perform(put("/machines/" + id).header(HttpHeaders.AUTHORIZATION, tokens.manager())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Drill Press 06b","model":"Bosch PBD 40","location":"Hall D","installedAt":"2025-02-03","serviceIntervalDays":90}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.name").value("Drill Press 06b"))
                .andExpect(jsonPath("$.location").value("Hall D"))
                .andExpect(jsonPath("$.serviceIntervalDays").value(90));

        assertThat(machines.findById(id).orElseThrow().getLocation()).isEqualTo("Hall D");
    }

    @Test
    void editingAnUnknownMachineIs404() throws Exception {
        mvc.perform(put("/machines/" + UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, tokens.manager())
                        .contentType(MediaType.APPLICATION_JSON).content(DRILL))
                .andExpect(status().isNotFound());
    }

    @Test
    void deletingAMachineAlsoDeletesItsHistory() throws Exception {
        UUID id = create(DRILL);
        jdbc.update("INSERT INTO maintenance_events (machine_id, performed_at, type, description, performed_by) "
                + "VALUES (?, now(), 'INSPECTION', 'Checked', 'tech1')", id);

        mvc.perform(delete("/machines/" + id).header(HttpHeaders.AUTHORIZATION, tokens.manager()))
                .andExpect(status().isNoContent());

        assertThat(machines.existsById(id)).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM maintenance_events WHERE machine_id = ?", Long.class, id)).isZero();
    }

    @Test
    void aMachineWithReportsCannotBeDeleted() throws Exception {
        UUID id = create(DRILL);
        reportService.create(new NewReport(UUID.fromString("00000000-0000-4000-8000-000000000001"), id, "Noise",
                new MockMultipartFile("image", "a.png", "image/png", TestImages.PNG), ImageType.PNG));

        mvc.perform(delete("/machines/" + id).header(HttpHeaders.AUTHORIZATION, tokens.manager()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Drill Press 06 still has reports, so it can't be deleted"));
        assertThat(machines.existsById(id)).isTrue();
    }

    @Test
    void deletingAnUnknownMachineIs404() throws Exception {
        mvc.perform(delete("/machines/" + UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, tokens.manager()))
                .andExpect(status().isNotFound());
    }

    @Test
    void anIdThatIsNotAUuidIs400() throws Exception {
        mvc.perform(delete("/machines/not-a-uuid").header(HttpHeaders.AUTHORIZATION, tokens.manager()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void invalidFieldsAre400() throws Exception {
        String[] invalid = {
                "{\"model\":\"M\",\"location\":\"L\",\"installedAt\":\"2025-01-01\",\"serviceIntervalDays\":30}",
                "{\"name\":\"  \",\"model\":\"M\",\"location\":\"L\",\"installedAt\":\"2025-01-01\",\"serviceIntervalDays\":30}",
                "{\"name\":\"N\",\"model\":\"M\",\"location\":\"L\",\"serviceIntervalDays\":30}",
                "{\"name\":\"N\",\"model\":\"M\",\"location\":\"L\",\"installedAt\":\"2025-01-01\",\"serviceIntervalDays\":0}",
                "{\"name\":\"N\",\"model\":\"M\",\"location\":\"L\",\"installedAt\":\"2025-01-01\"}",
                "{\"name\":\"N\",\"model\":\"M\",\"location\":\"L\",\"installedAt\":\"not a date\",\"serviceIntervalDays\":30}",
                "{\"name\":\"" + "x".repeat(101) + "\",\"model\":\"M\",\"location\":\"L\",\"installedAt\":\"2025-01-01\",\"serviceIntervalDays\":30}",
        };
        for (String body : invalid) {
            mvc.perform(post("/machines").header(HttpHeaders.AUTHORIZATION, tokens.manager())
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
        }
    }

    @Test
    void techniciansGet403AndNothingChanges() throws Exception {
        long before = machines.count();
        mvc.perform(post("/machines").header(HttpHeaders.AUTHORIZATION, tokens.technician())
                        .contentType(MediaType.APPLICATION_JSON).content(DRILL))
                .andExpect(status().isForbidden());
        assertThat(machines.count()).isEqualTo(before);
    }

    private UUID create(String body) throws Exception {
        String response = mvc.perform(post("/machines").header(HttpHeaders.AUTHORIZATION, tokens.manager())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(response).get("id").asText());
    }
}
