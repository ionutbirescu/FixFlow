package com.fixflow.mcp.tool;

import com.fixflow.contracts.api.MachineDto;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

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
}
