package com.fixflow.read;

import com.fixflow.contracts.ai.AiReportService;
import com.fixflow.contracts.ai.MockAiReportService;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("mock")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "fixflow.jwt.secret=test-jwt-secret-key-at-least-32-bytes-long",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration"
})
class ReadServerApplicationTests {

    @Autowired
    private AiReportService aiReportService;

    @Autowired
    private Flyway flyway;

    @Autowired
    private MockMvc mockMvc;

    @Value("${server.port}")
    private int serverPort;

    @Test
    void contextLoadsWithMockAiAndSharedSchema() {
        assertThat(aiReportService).isInstanceOf(MockAiReportService.class);
        assertThat(serverPort).isEqualTo(8082);
        assertThat(flyway.info().applied())
                .extracting(MigrationInfo::getVersion)
                .extracting(Object::toString)
                .containsExactly("1", "2");
    }

    @Test
    void actuatorHealthIsOpenWhileQueryEndpointsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"UP\"}", true));

        mockMvc.perform(get("/machines"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/reports"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/images/00000000-0000-4000-8000-000000000001"))
                .andExpect(status().isUnauthorized());
    }
}
