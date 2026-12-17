package fr.medilink.auth;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "accounts")
class Account {
    @Id String id;
    String email;
    String displayName;
    String passwordHash;
    String role;
    String status;
    String professionalNumber;
    Instant createdAt;

    protected Account() {}

    Account(String email, String name, String hash, String role, String status, String professionalNumber) {
        this.id = UUID.randomUUID().toString();
        this.email = email;
        this.displayName = name;
        this.passwordHash = hash;
        this.role = role;
        this.status = status;
        this.professionalNumber = professionalNumber;
        this.createdAt = Instant.now();
    }

    View view() {
        return new View(id, email, displayName, role, status, professionalNumber);
    }

    record View(String id, String email, String displayName, String role, String status, String professionalNumber) {}
}
