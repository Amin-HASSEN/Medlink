# Architecture et données

## Flux applicatifs

```mermaid
flowchart LR
    User[Patient, médecin ou administrateur] --> UI[React]
    UI --> G[Gateway WebFlux]
    G --> A[Identité]
    G --> P[Planning]
    G --> R[Dossiers]
    G --> N[Notifications]
    A -. JWKS RS256 .-> G
    A -. JWKS RS256 .-> P
    A -. JWKS RS256 .-> R
    A -. JWKS RS256 .-> N
    R -->|Relation de soins et JWT| P
    R -->|SOAP| H[SI hospitalier]
    P -->|Outbox| Q[RabbitMQ]
    R -->|Outbox| Q
    Q -->|Livraisons et rejeux| N
    UI -->|Jeton lié à la salle et au participant| J[Jitsi autohébergé]
```

## Déploiement Docker

```mermaid
flowchart TB
    Browser[Navigateur] -->|5173 en local| FE
    Developer[Tests et outils locaux] -->|8080 en local| SG
    subgraph Edge[Réseau Docker edge]
      FE[Nginx et React] --> SG[Gateway 8080]
    end
    subgraph App[Réseau Docker medilink]
      SG --> AUTH[Auth 8081]
      SG --> APPT[Rendez-vous 8082]
      SG --> RECORD[Dossiers 8083]
      SG --> NOTIF[Notifications 8084]
      AUTH --> MAIL[Mailpit en développement]
      RECORD --> SOAP[Mock SOAP en développement]
      APPT --> RABBIT[RabbitMQ]
      RECORD --> RABBIT
      RABBIT --> NOTIF
      AUTH --> MYSQL[MySQL avec quatre bases et utilisateurs séparés]
      APPT --> MYSQL
      RECORD --> MYSQL
      NOTIF --> MYSQL
    end
    MYSQL --> D1[(mysql-data)]
    RABBIT --> D2[(rabbit-data)]
    AUTH --> D3[(jwt-data en développement)]
```

## Identité

```mermaid
erDiagram
    ACCOUNTS ||--o{ ACTION_TOKENS : "émet"
    ACCOUNTS ||--o{ REFRESH_TOKENS : "détient"
    ACCOUNTS {
      string id PK
      string email UK
      string role
      string status
      string password_hash
    }
    ACTION_TOKENS {
      string token_hash PK
      string account_id FK
      string purpose
      timestamp expires_at
    }
    REFRESH_TOKENS {
      string token_hash PK
      string account_id FK
      string family
      boolean consumed
      boolean revoked
    }
```

## Rendez-vous

```mermaid
erDiagram
    SPECIALTIES ||--o{ DOCTORS : "classifie"
    DOCTORS ||--o{ AVAILABILITY_SLOTS : "publie"
    DOCTORS ||--o{ APPOINTMENTS : "assure"
    AVAILABILITY_SLOTS ||--o{ APPOINTMENTS : "occupe"
    APPOINTMENTS ||--o| BOOKING_REQUESTS : "résulte de"
    APPOINTMENTS {
      string id PK
      string doctor_id FK
      string patient_id
      string slot_id FK
      timestamp starts_at
      timestamp ends_at
      string active_slot UK
    }
    BOOKING_REQUESTS {
      string patient_id PK
      string request_key PK
      string appointment_id FK
    }
    EVENT_OUTBOX {
      string id PK
      string routing_key
      blob body
      timestamp next_attempt
    }
```

Les transactions de réservation verrouillent le profil du médecin et vérifient `existing.start < requested.end AND existing.end > requested.start`. L’index unique sur `active_slot` protège la réservation d’un même créneau. Les rendez-vous annulés libèrent le créneau et restent dans l’historique.

## Dossiers

```mermaid
erDiagram
    CONSENTS {
      string patient_id PK
      string doctor_id PK
      timestamp expires_at
      boolean active
    }
    MEDICAL_RECORDS {
      string id PK
      string patient_id
      string author_id
      string kind
      string key_id
      blob ciphertext
    }
    RECORD_AUDIT {
      string id PK
      string record_id
      string patient_id
      string actor_id
      string purpose
      string client_ip
      string correlation_id
      boolean succeeded
    }
    EVENT_OUTBOX {
      string id PK
      string routing_key
      blob body
    }
```

`record_audit.record_id` est un lien logique, sans clé étrangère. Le journal conserve les tentatives portant sur un identifiant inexistant ou une entrée supprimée.

## Notifications

```mermaid
erDiagram
    PROCESSED_EVENTS o|..o{ NOTIFICATIONS : "événement source"
    PROCESSED_EVENTS {
      string event_id PK
      string event_type
      timestamp processed_at
    }
    NOTIFICATIONS {
      string id PK
      string event_id
      string appointment_id
      string recipient_id
      timestamp read_at
    }
    REMINDERS {
      string appointment_id PK
      string recipient_id PK
      timestamp due_at
      boolean finished
    }
```

La relation événement et notification est logique. Un rappel planifié peut avoir une origine temporelle sans identifiant d’événement.
