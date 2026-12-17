package fr.medilink.appointment;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "doctors")
class Doctor {
    @Id String id;
    String name;
    String specialtyId;
    String clinic;
    String city;
    String bio;
    boolean listed;

    protected Doctor() {}

    Doctor(String id) {
        this.id = id;
    }

    void update(SchedulingController.DoctorInput input) {
        name = input.name();
        specialtyId = input.specialtyId().toString();
        clinic = input.clinic();
        city = input.city();
        bio = input.bio();
        listed = input.listed();
    }
}
