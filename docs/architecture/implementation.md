# Plan de construction

1. Créer les projets Maven et l’infrastructure Compose. Quatre bases MySQL et quatre identités SQL isolent les services.
2. Implémenter l’identité et les tests de connexion, rotation et rôles. Auth publie une JWKS et les autres services vérifient la signature RS256, l’émetteur et l’audience.
3. Implémenter les créneaux et la réservation. Chaque écriture de planning verrouille la ligne du médecin pour sérialiser le contrôle des chevauchements.
4. Implémenter le dossier chiffré. Une consultation confirmée ou terminée établit la relation de soins, et le consentement du patient limite l’accès. Le service interroge le planning sur le réseau interne.
5. Publier depuis une outbox transactionnelle. Les confirmations et retours RabbitMQ déterminent quand retirer un événement de l’outbox. Le consommateur déduplique dans sa transaction MySQL.
6. Exposer les API via Gateway WebFlux. Le frontend appelle des routes relatives, avec jeton d’accès en mémoire et cookie de renouvellement HttpOnly. L’environnement de développement fournit un courrier SMTP local.
7. Valider les modules isolément, puis exécuter les scénarios de réservation, indisponibilité, file morte et duplicata sur Compose.

La vidéo repose sur un Jitsi hébergé par l’exploitant, configuré en authentification JWT obligatoire. Les rendez-vous confirmés fournissent des jetons liés à une salle et à un participant. La configuration par défaut désactive l’intégration.

## Livrables par phase

| Phase | Fichiers et projets principaux | Vérification |
| --- | --- | --- |
| 1. Architecture | Ce plan, `docs/architecture/diagrams.md` | Contrats de séparation des bases et compatibilité du BOM |
| 2. Infrastructure | `backend/pom.xml`, `docker-compose.yml`, `.env.example`, `infrastructure/mysql/`, `infrastructure/rabbitmq/` | `docker compose config --quiet` |
| 3. Identité | `backend/auth-service/`, conventions Web et JWT de `backend/platform-core/` | `mvn -f backend/pom.xml -B -ntp -pl auth-service -am test` |
| 4. Planning | `backend/appointment-service/`, réservation transactionnelle et accès vidéo | `mvn -f backend/pom.xml -B -ntp -pl appointment-service -am test` |
| 5. Dossiers | `backend/record-service/`, `infrastructure/soap/mock.py` | `mvn -f backend/pom.xml -B -ntp -pl record-service -am test` |
| 6. Événements | Outbox dans `backend/platform-core/`, `backend/notification-service/`, `docs/events/catalog.md` | `mvn -f backend/pom.xml -B -ntp -pl notification-service -am test` |
| 7. Gateway | `backend/api-gateway/` avec WebFlux et contrôle des routes | `mvn -f backend/pom.xml -B -ntp -pl api-gateway -am test` |
| 8. Application web | `frontend/`, interface française, trois espaces et Swagger | `npm ci` et `npm run build` dans `frontend/` |
| 9. Intégration | Sondes Compose, tests Testcontainers et `frontend/test/` | `mvn -f backend/pom.xml -B -ntp verify`, `docker compose up --build -d --wait`, `npm run test:e2e` dans `frontend/` |
| 10. Démonstration | `README.md`, `docs/api/`, `docs/security/`, `infrastructure/scripts/demo.py` | `python infrastructure/scripts/demo.py` |
