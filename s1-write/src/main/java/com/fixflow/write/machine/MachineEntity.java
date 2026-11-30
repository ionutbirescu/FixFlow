package com.fixflow.write.machine;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.util.UUID;

/** A machine, in the {@code machines} table. S1 is the only service that writes it. */
@Entity
@Table(name = "machines")
public class MachineEntity {

    @Id
    private UUID id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, length = 100)
    private String model;

    @Column(nullable = false, length = 100)
    private String location;

    @Column(name = "installed_at", nullable = false)
    private LocalDate installedAt;

    /** Days between preventive services */
    @Column(name = "service_interval_days", nullable = false)
    private int serviceIntervalDays;

    protected MachineEntity() {
        // for JPA
    }

    public MachineEntity(UUID id, String name, String model, String location, LocalDate installedAt, int serviceIntervalDays) {
        this.id = id;
        this.name = name;
        this.model = model;
        this.location = location;
        this.installedAt = installedAt;
        this.serviceIntervalDays = serviceIntervalDays;
    }

    /** Replaces every editable field ({@code PUT /machines/{id}}). */
    public void update(String name, String model, String location, LocalDate installedAt, int serviceIntervalDays) {
        this.name = name;
        this.model = model;
        this.location = location;
        this.installedAt = installedAt;
        this.serviceIntervalDays = serviceIntervalDays;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getModel() {
        return model;
    }

    public String getLocation() {
        return location;
    }

    public LocalDate getInstalledAt() {
        return installedAt;
    }

    public int getServiceIntervalDays() {
        return serviceIntervalDays;
    }
}
