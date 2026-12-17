# Événements RabbitMQ

| Échange | Clé de routage | Type v1 | Éditeur |
| --- | --- | --- | --- |
| `medilink.events` | `appointment.booked` | `AppointmentBooked` | Rendez-vous |
| `medilink.events` | `appointment.confirmed` | `AppointmentConfirmed` | Rendez-vous |
| `medilink.events` | `appointment.cancelled` | `AppointmentCancelled` | Rendez-vous |
| `medilink.events` | `consultation.completed` | `ConsultationCompleted` | Rendez-vous |
| `medilink.events` | `record.accessed` | `RecordAccessed` | Dossiers |

La file durable `medilink.notifications.appointments` a quatre liaisons explicites pour les événements de rendez-vous. Elle utilise l’échange topic `medilink.dlx` et la clé `medilink.notifications.dead` pour la file morte du même nom. La file `medilink.audit.events` reçoit les métadonnées d’audit, utiles aux intégrations internes, avec expiration après sept jours et limite de 100 000 messages. Le journal de référence est la table SQL `record_audit`.

Exemple `appointment.booked`. Les autres événements de rendez-vous utilisent la même structure de charge utile et leur propre type.

```json
{
  "eventId": "83274406-1363-4df8-ac4d-338d48189f06",
  "type": "AppointmentBooked",
  "version": 1,
  "occurredAt": "2026-12-17T10:30:00Z",
  "correlationId": "0655c322-8bbc-43d7-8f7f-b34c76c74f44",
  "payload": {
    "appointmentId": "2f628d28-99df-482e-ae80-37bb4a818b90",
    "patientId": "c4b6a2c6-e84e-410e-a06d-f3a2e99acb45",
    "doctorId": "71750aad-e25d-4906-a914-eca5c1401a8f",
    "startsAt": "2026-12-18T10:30:00Z"
  }
}
```

Exemple `record.accessed`. L’identifiant renvoie à l’audit enregistré dans le service Dossiers.

```json
{
  "eventId": "85fb52eb-c6c7-4771-b3bc-fc7580e6fa09",
  "type": "RecordAccessed",
  "version": 1,
  "occurredAt": "2026-12-17T10:32:00Z",
  "correlationId": "8abf3b45-c318-4a55-a1d9-3dae2c58c60d",
  "payload": {
    "auditId": "8a95bc74-15ab-488b-9bd2-c81cd79092bc",
    "action": "READ",
    "succeeded": true
  }
}
```

Le relais sélectionne une ligne de l’outbox avec `FOR UPDATE SKIP LOCKED`. Il publie en mode persistant, attend la confirmation et vérifie le retour de routage obligatoire. Les échecs restent dans l’outbox avec un délai croissant borné à cinq minutes. Une panne avant la suppression de la ligne peut entraîner une nouvelle livraison avec le même identifiant.

Le consommateur commence sa transaction avec l’insertion de `eventId` dans `processed_events`. Le traitement et l’insertion sont validés ensemble. Spring AMQP acquitte le message après le retour de la transaction. Un échec provoque deux nouvelles tentatives après la première, puis un rejet vers la file morte. Examinez les erreurs et effectuez un rejeu contrôlé avec le même identifiant après correction.

La confirmation planifie un rappel 24 heures avant le début. L’annulation et la fin de la consultation rendent inactifs les rappels en attente. Le planificateur persiste les rappels dus dans la même transaction que leur marquage.
