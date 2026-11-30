package com.fixflow.read.machine;

import com.fixflow.contracts.api.MachineDto;
import com.fixflow.contracts.api.MaintenanceEventDto;
import com.fixflow.read.error.ResourceNotFoundException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Serves {@code GET /machines} and {@code GET /machines/{id}/history} on S2.
 */
@RestController
@RequestMapping("/machines")
public class MachineController {

    private final MachineQueryRepository machineQueryRepository;

    public MachineController(MachineQueryRepository machineQueryRepository) {
        this.machineQueryRepository = machineQueryRepository;
    }

    @GetMapping
    public List<MachineDto> listMachines() {
        return machineQueryRepository.findAll();
    }

    @GetMapping("/{id}/history")
    public List<MaintenanceEventDto> getMachineHistory(@PathVariable UUID id) {
        if (!machineQueryRepository.existsById(id)) {
            throw new ResourceNotFoundException("Machine", id);
        }
        return machineQueryRepository.findHistoryByMachineId(id);
    }
}
