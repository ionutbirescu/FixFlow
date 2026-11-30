package com.fixflow.write.machine;

import com.fixflow.contracts.api.MachineDto;
import com.fixflow.contracts.api.MachineRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** {@code POST/PUT/DELETE /machines} (MANAGER only, see {@code SecurityConfig}). Reading machines is S2's job. */
@RestController
@RequestMapping("/machines")
public class MachineController {

    private final MachineService machineService;

    public MachineController(MachineService machineService) {
        this.machineService = machineService;
    }

    /** 201 with the new machine, or 400. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MachineDto create(@RequestBody MachineRequest request) {
        return machineService.create(request);
    }

    /** 200 with the machine as saved, 400 or 404. */
    @PutMapping("/{id}")
    public MachineDto update(@PathVariable UUID id, @RequestBody MachineRequest request) {
        return machineService.update(id, request);
    }

    /** 204, 404, or 409 when the machine still has reports. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        machineService.delete(id);
    }
}
