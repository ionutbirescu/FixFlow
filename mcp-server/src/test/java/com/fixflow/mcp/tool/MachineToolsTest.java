package com.fixflow.mcp.tool;

import com.fixflow.contracts.api.MachineDto;
import com.fixflow.contracts.api.MaintenanceEventDto;
import com.fixflow.mcp.AbstractMcpServerIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class MachineToolsTest extends AbstractMcpServerIntegrationTest {

    private static final UUID CNC_LATHE_ID = UUID.fromString("00000000-0000-4000-8000-000000000101");
    private static final UUID HYDRAULIC_PRESS_ID = UUID.fromString("00000000-0000-4000-8000-000000000102");
    private static final UUID CONVEYOR_BELT_ID = UUID.fromString("00000000-0000-4000-8000-000000000103");
    private static final UUID AIR_COMPRESSOR_ID = UUID.fromString("00000000-0000-4000-8000-000000000104");
    private static final UUID WELDING_ROBOT_ID = UUID.fromString("00000000-0000-4000-8000-000000000105");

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

    @Test
    void getMachineHistoryReturnsNewestEventsFirstUpToTheLimit() {
        List<MaintenanceEventDto> history = machineTools.getMachineHistory(CNC_LATHE_ID, 3);

        assertThat(history).hasSize(3);
        assertThat(history).allMatch(event -> event.machineId().equals(CNC_LATHE_ID));
        assertThat(history.stream().map(MaintenanceEventDto::performedAt))
                .isSortedAccordingTo((a, b) -> b.compareTo(a));
    }

    @Test
    void getMachineHistoryReturnsEverythingWhenTheLimitExceedsTheHistory() {
        List<MaintenanceEventDto> history = machineTools.getMachineHistory(CNC_LATHE_ID, 100);

        assertThat(history).hasSize(6);
    }

    @Test
    void getMachineHistoryClampsANonPositiveLimitToAtLeastOne() {
        List<MaintenanceEventDto> history = machineTools.getMachineHistory(CNC_LATHE_ID, 0);

        assertThat(history).hasSize(1);
    }

    @Test
    void getMachineHistoryReturnsEmptyForAMachineWithNoEvents() {
        assertThat(machineTools.getMachineHistory(UUID.randomUUID(), 10)).isEmpty();
    }

    @Test
    void getMaintenanceScheduleReturnsNullForAnUnknownMachine() {
        assertThat(machineTools.getMaintenanceSchedule(UUID.randomUUID())).isNull();
    }

    @Test
    void getMaintenanceScheduleForCncLatheIsDueInTwentyFiveDays() {
        MaintenanceScheduleResult schedule = machineTools.getMaintenanceSchedule(CNC_LATHE_ID);

        assertThat(schedule).isNotNull();
        assertThat(schedule.machineId()).isEqualTo(CNC_LATHE_ID);
        assertThat(schedule.serviceIntervalDays()).isEqualTo(90);
        assertThat(schedule.lastPreventiveServiceAt()).isNotNull();
        assertThat(schedule.daysUntilDue()).isEqualTo(25);
    }

    @Test
    void getMaintenanceScheduleForHydraulicPressIsSeventyDaysOverdue() {
        MaintenanceScheduleResult schedule = machineTools.getMaintenanceSchedule(HYDRAULIC_PRESS_ID);

        assertThat(schedule).isNotNull();
        assertThat(schedule.daysUntilDue()).isEqualTo(-70);
    }

    @Test
    void getMaintenanceScheduleForConveyorBeltIsDueInThreeDays() {
        MaintenanceScheduleResult schedule = machineTools.getMaintenanceSchedule(CONVEYOR_BELT_ID);

        assertThat(schedule).isNotNull();
        assertThat(schedule.daysUntilDue()).isEqualTo(3);
    }

    @Test
    void getMaintenanceScheduleForAirCompressorIsDueInEightDays() {
        MaintenanceScheduleResult schedule = machineTools.getMaintenanceSchedule(AIR_COMPRESSOR_ID);

        assertThat(schedule).isNotNull();
        assertThat(schedule.daysUntilDue()).isEqualTo(8);
    }

    @Test
    void getMaintenanceScheduleForWeldingRobotIsDueInThirtyFiveDays() {
        MaintenanceScheduleResult schedule = machineTools.getMaintenanceSchedule(WELDING_ROBOT_ID);

        assertThat(schedule).isNotNull();
        assertThat(schedule.daysUntilDue()).isEqualTo(35);
    }
}
