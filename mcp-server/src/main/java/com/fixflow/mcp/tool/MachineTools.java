package com.fixflow.mcp.tool;

import com.fixflow.contracts.api.MachineDto;
import com.fixflow.contracts.api.MaintenanceEventDto;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class MachineTools {

    private final MachineQueryRepository machineQueryRepository;

    public MachineTools(MachineQueryRepository machineQueryRepository) {
        this.machineQueryRepository = machineQueryRepository;
    }

    @Tool(name = "get_machine", description = "Get a machine's name, model, location, install date and preventive service interval")
    public MachineDto getMachine(@ToolParam(description = "UUID of the machine") UUID machineId) {
        return machineQueryRepository.findById(machineId).orElse(null);
    }

    @Tool(name = "get_machine_history", description = "Get a machine's most recent maintenance events, newest first")
    public List<MaintenanceEventDto> getMachineHistory(
            @ToolParam(description = "UUID of the machine") UUID machineId,
            @ToolParam(description = "Maximum number of events to return") int limit) {
        int boundedLimit = Math.clamp(limit, 1, 100);
        return machineQueryRepository.findHistoryByMachineId(machineId, boundedLimit);
    }

    @Tool(name = "get_maintenance_schedule", description = "Get a machine's next preventive service due date and how many days until it is due (negative when overdue)")
    public MaintenanceScheduleResult getMaintenanceSchedule(@ToolParam(description = "UUID of the machine") UUID machineId) {
        return machineQueryRepository.findMaintenanceSchedule(machineId).orElse(null);
    }
}
