# Référence API v1

Point d’entrée local `http://localhost:8080`. Pour les routes protégées, transmettez `Authorization: Bearer <accessToken>`. Le corps est en JSON et les dates sont des timestamps ISO 8601. Les **identifiants** sont des UUID. Les tableaux paginés acceptent `page` à partir de zéro.

Les requêtes d’authentification utilisant le cookie doivent porter l’en-tête `Origin` correspondant à `PUBLIC_ORIGIN`. Le navigateur l’ajoute automatiquement lors des POST. Les erreurs métier utilisent `application/problem+json` et indiquent leur référence dans `X-Correlation-ID`.

## Identité

| Méthode et chemin | Corps ou résultat |
| --- | --- |
| POST `/api/auth/register` | `email`, `name`, `password` |
| POST `/api/auth/doctor-requests` | Même corps avec `professionalNumber` |
| POST `/api/auth/activation/request` | `email` |
| POST `/api/auth/activation` | `token` reçu dans le lien |
| POST `/api/auth/password/request` | `email` |
| POST `/api/auth/password/reset` | `token`, `password` |
| POST `/api/auth/login` | `email`, `password`. Retourne `accessToken` et `account`, pose le cookie |
| POST `/api/auth/refresh` | Renouvelle la session depuis le cookie |
| POST `/api/auth/logout` | Révoque la famille de déconnexion |
| GET, PATCH `/api/auth/me` | Profil courant. PATCH accepte `name` |
| GET `/api/auth/admin/users` | Liste des comptes, administrateur |
| PATCH `/api/auth/admin/users/{id}/status` | `status` parmi `ACTIVE`, `DISABLED` et `REJECTED`, administrateur |

La JWKS est sur le réseau interne à `http://auth-service:8081/internal/jwks`. Le rôle ne fait partie d’aucun contrat public de création de compte.

## Rendez-vous

| Méthode et chemin | Corps ou résultat |
| --- | --- |
| GET `/api/doctors` | Annuaire public. Filtres `q`, `specialty`, `page` |
| GET `/api/doctors/{id}`, `/api/doctors/{id}/slots` | Profil publié et créneaux libres |
| GET `/api/doctors/specialties` | Catalogue public |
| POST `/api/doctors/specialties`, PUT `/api/doctors/specialties/{id}` | `name`, administrateur |
| DELETE `/api/doctors/specialties/{id}` | Supprime une spécialité sans profil associé |
| GET, PUT `/api/doctors/me/profile` | `name`, `specialtyId`, `clinic`, `city`, `bio`, `listed` pour la mise à jour |
| GET, POST `/api/doctors/me/availability` | POST accepte `startsAt` et `endsAt`, médecin |
| DELETE `/api/doctors/me/availability/{slot}` | Retire un créneau sans historique de réservation |
| GET `/api/appointments` | Historique filtré par rôle et identité |
| POST `/api/appointments` | `doctorId`, `slotId` et en-tête `Idempotency-Key`, patient |
| PATCH `/api/appointments/{id}/status` | `status`, selon la transition et le rôle du participant |
| POST `/api/appointments/{id}/video` | URL et date d’expiration, participants du rendez-vous confirmé |

Le serveur attribue `PENDING` à la création. Le médecin concerné accepte avec `CONFIRMED`, puis peut passer à `COMPLETED` à partir de l’heure de début ou à `NO_SHOW` après l’heure de fin. Les participants peuvent annuler les rendez-vous en attente ou confirmés avant leur fin. La salle Jitsi ouvre dix minutes avant le début, lorsqu’elle est configurée.

Exemple de réservation avec un identifiant d’idempotence fourni par le client.

```http
POST /api/appointments
Authorization: Bearer <accessToken>
Content-Type: application/json
Idempotency-Key: 857d8d6e-52dc-4bb2-9a67-99ff5c224071

{
  "doctorId": "71750aad-e25d-4906-a914-eca5c1401a8f",
  "slotId": "d1620c02-dff7-4434-92f3-66850dc7e67e"
}
```

Rejouez la requête avec la même clé si la réponse a été perdue. Un chevauchement ou une réutilisation de la clé avec des paramètres différents donne HTTP 409.

## Dossiers et consentements

| Méthode et chemin | Corps ou résultat |
| --- | --- |
| GET `/api/records/patients/{patient}` | Liste paginée, 50 entrées par page |
| GET `/api/records/patients/{patient}/{id}` | Contenu individuel |
| POST `/api/records/patients/{patient}` | `kind`, `title`, `text`, ou `filename` et `base64` pour un fichier jusqu’à 1,5 Mo |
| PUT `/api/records/patients/{patient}/{id}` | Modification de même type par l’auteur |
| DELETE `/api/records/patients/{patient}/{id}` | Suppression logique par l’auteur |
| POST `/api/records/patients/{patient}/hospital-import` | Importe la référence du SI hospitalier, médecin autorisé |
| GET `/api/records/admin/audit` | Métadonnées d’audit, administrateur |
| GET `/api/consents` | Consentements détenus par le patient courant |
| PUT `/api/consents/{doctor}` | `expiresAt` dans les 365 jours à venir, patient |
| DELETE `/api/consents/{doctor}` | Révocation, patient |

Les types sont `PROFILE`, `HISTORY`, `DIAGNOSIS`, `ALLERGY`, `PRESCRIPTION`, `CONSULTATION_REPORT`, `DOCUMENT` et `HOSPITAL_REFERENCE`. Un patient peut saisir son profil, ses antécédents, ses allergies et ses documents. Le médecin autorisé dispose des types cliniques. `HOSPITAL_REFERENCE` résulte de l’import SOAP.

## Notifications

| Méthode et chemin | Corps ou résultat |
| --- | --- |
| GET `/api/notifications` | Historique du destinataire courant |
| PATCH `/api/notifications/{id}/read` | Marque comme lue une notification du destinataire courant |

Chaque notification comporte un identifiant de rendez-vous, un type, la date du rendez-vous, la date de réception et la date de lecture éventuelle.
