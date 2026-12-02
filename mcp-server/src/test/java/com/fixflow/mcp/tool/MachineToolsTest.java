package com.fixflow.mcp.tool;

import com.fixflow.contracts.api.MachineDto;
import com.fixflow.mcp.AbstractMcpServerIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class MachineToolsTest extends AbstractMcpServerIntegrationTest {

    private static final UUID CNC_LATHE_ID = UUID.fromString("00000000-0000-4000-8000-000000000101");

    @Autowired
    private MachineTools machineTools;

    @Test
    void getMachineReturnsTheSeededMachine() {
        MachineDto machine = machineTools.getMachine(CNC_LATHE_ID);

        assertThat(machine).isNotNull();
        assertThat(machine.id()).isEqualTo(CNC_LATHE_ID);
        assertThat(machine.name()).isEqualTo("CNC Lathe 01");
        assertThat(machine.model()).isEqualTo("Haas ST-10");
        assertThat(machine.location()).isEqualTo("Hall A");
        assertThat(machine.installedAt()).isEqualTo(LocalDate.of(2021, 3, 10));
        assertThat(machine.serviceIntervalDays()).isEqualTo(90);
    }

    @Test
    void getMachineReturnsNullForAnUnknownMachine() {
        assertThat(machineTools.getMachine(UUID.randomUUID())).isNull();
    }
}
