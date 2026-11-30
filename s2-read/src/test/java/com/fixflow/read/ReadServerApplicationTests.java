package com.fixflow.read;

import com.fixflow.contracts.ai.AiReportService;
import com.fixflow.contracts.ai.MockAiReportService;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("mock")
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
}
