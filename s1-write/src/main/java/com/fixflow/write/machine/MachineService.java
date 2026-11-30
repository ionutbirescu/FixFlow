package com.fixflow.write.machine;

import com.fixflow.contracts.api.MachineDto;
import com.fixflow.contracts.api.MachineRequest;
import com.fixflow.write.error.ApiException;
import com.fixflow.write.report.ReportRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Machine management for managers. Deleting a machine also deletes its maintenance history, but never its reports. */
@Service
public class MachineService {

    private static final Logger log = LoggerFactory.getLogger(MachineService.class);

    static final int MAX_TEXT_LENGTH = 100;
    static final int MAX_SERVICE_INTERVAL_DAYS = 3650;

    private final MachineRepository machines;
    private final ReportRepository reports;

    public MachineService(MachineRepository machines, ReportRepository reports) {
        this.machines = machines;
        this.reports = reports;
    }

    @Transactional
    public MachineDto create(MachineRequest request) {
        Fields fields = validate(request);
        MachineEntity machine = machines.save(new MachineEntity(UUID.randomUUID(), fields.name, fields.model,
                fields.location, request.installedAt(), request.serviceIntervalDays()));
        log.info("Created machine {} '{}'", machine.getId(), machine.getName());
        return toDto(machine);
    }

    @Transactional
    public MachineDto update(UUID id, MachineRequest request) {
        Fields fields = validate(request);
        MachineEntity machine = machines.findById(id).orElseThrow(() -> notFound(id));
        machine.update(fields.name, fields.model, fields.location, request.installedAt(), request.serviceIntervalDays());
        log.info("Updated machine {} '{}'", id, machine.getName());
        return toDto(machine);
    }

    /** @throws ApiException 404 for an unknown machine, 409 when reports still refer to it */
    @Transactional
    public void delete(UUID id) {
        MachineEntity machine = machines.findById(id).orElseThrow(() -> notFound(id));
        if (reports.existsByMachineId(id)) {
            throw stillHasReports(machine);
        }
        try {
            machines.delete(machine);
            machines.flush();
        } catch (DataIntegrityViolationException e) {
            // A report was uploaded for it between the check and the delete
            throw stillHasReports(machine);
        }
        log.info("Deleted machine {} '{}'", id, machine.getName());
    }

    public static MachineDto toDto(MachineEntity machine) {
        return new MachineDto(machine.getId(), machine.getName(), machine.getModel(), machine.getLocation(),
                machine.getInstalledAt(), machine.getServiceIntervalDays());
    }

    private static Fields validate(MachineRequest request) {
        if (request == null) {
            throw badRequest("name, model, location, installedAt and serviceIntervalDays are required");
        }
        Fields fields = new Fields(text("name", request.name()), text("model", request.model()),
                text("location", request.location()));
        if (request.installedAt() == null) {
            throw badRequest("installedAt is required (an ISO-8601 date, e.g. 2024-05-20)");
        }
        if (request.serviceIntervalDays() < 1 || request.serviceIntervalDays() > MAX_SERVICE_INTERVAL_DAYS) {
            throw badRequest("serviceIntervalDays must be between 1 and " + MAX_SERVICE_INTERVAL_DAYS);
        }
        return fields;
    }

    private static String text(String field, String value) {
        String text = value == null ? "" : value.strip();
        if (text.isEmpty()) {
            throw badRequest(field + " is required");
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            throw badRequest(field + " must be at most " + MAX_TEXT_LENGTH + " characters long");
        }
        return text;
    }

    private static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }

    private static ApiException notFound(UUID id) {
        return new ApiException(HttpStatus.NOT_FOUND, "Machine " + id + " not found");
    }

    private static ApiException stillHasReports(MachineEntity machine) {
        return new ApiException(HttpStatus.CONFLICT,
                machine.getName() + " still has reports, so it can't be deleted");
    }

    private record Fields(String name, String model, String location) {
    }
}
