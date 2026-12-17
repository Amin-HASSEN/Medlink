# MediLink

MediLink est une plateforme académique de téléconsultation. Les patients recherchent un médecin, réservent un créneau et gèrent leur dossier et leurs consentements. Les médecins publient leurs disponibilités et suivent leurs consultations. L’administration valide les comptes professionnels, gère les spécialités et consulte le journal d’accès.

## Démarrage local

Prérequis pour ce parcours : Docker Desktop ou Docker Engine avec Docker Compose v2. Le développement hors conteneur demande aussi Java 17, Maven 3.9+, Node.js 22 et npm. Le script de démonstration utilise Python 3.

Générez les secrets locaux une fois depuis la racine du projet.

```powershell
powershell -ExecutionPolicy Bypass -File infrastructure/scripts/init-env.ps1
```

```sh
sh infrastructure/scripts/init-env.sh
```

Sur votre système, exécutez le script correspondant puis lancez la plateforme.

```sh
docker compose config --quiet
docker compose up --build
```

| Interface | Adresse locale |
| --- | --- |
| Application en français | [http://localhost:5173](http://localhost:5173) |
| API Gateway | [http://localhost:8080](http://localhost:8080) |
| Swagger UI | [http://localhost:5173/documentation-api](http://localhost:5173/documentation-api) |
| Boîte SMTP de développement | [http://localhost:8025](http://localhost:8025) |
| Administration RabbitMQ | [http://localhost:15672](http://localhost:15672) |

Le fichier ignoré `.env` contient le compte d’administration de démonstration `BOOTSTRAP_ADMIN_EMAIL` et son mot de passe généré `BOOTSTRAP_ADMIN_PASSWORD`. Créez un compte patient et une demande médecin depuis l’interface, puis ouvrez leurs liens d’activation dans la boîte SMTP locale. Le médecin doit ensuite être approuvé par l’administrateur. Pour générer automatiquement des comptes fictifs, exécutez la démonstration ci-dessous.

Les interfaces d’administration locales sont liées à l’adresse de bouclage. Les connexions directes MySQL et AMQP emploient les ports 3306 et 5672. Si votre machine utilise déjà MySQL, ajoutez `MYSQL_HOST_PORT=13306` à `.env`. Le port interne reste 3306.

## Architecture

| Projet | Responsabilité | Port interne | Base et utilisateur SQL |
| --- | --- | --- | --- |
| `api-gateway` | Point d’entrée, JWT, CORS, quotas, routage et disjoncteurs | 8080 | — |
| `auth-service` | Comptes, activation, approbation, sessions et JWKS | 8081 | `medilink_auth_db` · `medilink_auth` |
| `appointment-service` | Profils, spécialités, disponibilité, réservation et salles vidéo | 8082 | `medilink_appointments_db` · `medilink_appointments` |
| `record-service` | Dossiers chiffrés, consentements, journal et adaptateur SOAP | 8083 | `medilink_records_db` · `medilink_records` |
| `notification-service` | Notifications, rappels, boîte de réception et déduplication | 8084 | `medilink_notifications_db` · `medilink_notifications` |
| `frontend` | React, TypeScript, Vite, React Router et Nginx | 80 | — |

Les services métier utilisent Java 17, Spring Boot 3.5, Spring Security, JPA, Flyway, MySQL 8.4 et Actuator. Le Gateway est du Spring Cloud Gateway WebFlux. Son POM importe le BOM demandé `2025.0.0` et applique au Gateway la version corrective OSS 4.3.5 de la même ligne. [Compatibilité Spring Cloud et Boot](https://spring.io/blog/2025/05/29/spring-cloud-2025-0-0-is-abvailable/) · [Correctif Gateway](https://spring.io/security/cve-2026-47825/)

`backend/` contient le projet Maven parent, les cinq applications Spring et `platform-core`. `frontend/` contient l’application React et son projet npm. Les fichiers Compose à la racine construisent chaque partie depuis son propre dossier.

Chaque projet exécutable possède son POM, son Dockerfile, ses contrôleurs, sa configuration et ses tests. `platform-core` partage les conventions HTTP et événementielles. Chaque service possède ses entités et ses migrations. La communication entre domaines utilise des identifiants opaques, des API internes et RabbitMQ. Consultez les [diagrammes d’architecture, déploiement et données](docs/architecture/diagrams.md).

## API et événements

| Préfixe public | Service |
| --- | --- |
| `/api/auth/**` | Identité |
| `/api/doctors/**`, `/api/appointments/**` | Rendez-vous |
| `/api/records/**`, `/api/consents/**` | Dossiers |
| `/api/notifications/**` | Notifications |

La [référence de l’API](docs/api/reference.md) contient les corps et les règles d’autorisation. Les contrats OpenAPI sont exposés en développement sous `/api/openapi/auth`, `/api/openapi/appointments`, `/api/openapi/records` et `/api/openapi/notifications`.

`medilink.events` distribue `appointment.booked`, `appointment.confirmed`, `appointment.cancelled`, `consultation.completed` et `record.accessed`. Les éditeurs persistent leurs messages dans la même transaction que la modification métier. La file durable des notifications acquitte après traitement. Les livraisons invalides sont tentées trois fois, puis envoyées par `medilink.dlx` vers une file morte. Le consommateur utilise `processed_events` pour dédupliquer les livraisons. Le [catalogue des événements](docs/events/catalog.md) inclut les formats JSON et les noms de files.

## Vérification

Depuis la racine du projet, indiquez à Maven le POM de `backend/`.

```sh
mvn -f backend/pom.xml -B -ntp verify
mvn -f backend/pom.xml -B -ntp -pl auth-service -am test
mvn -f backend/pom.xml -B -ntp -pl appointment-service -am test
mvn -f backend/pom.xml -B -ntp -pl record-service,notification-service,api-gateway -am test
```

Les tests Testcontainers nécessitent un moteur Docker actif. Ils vérifient le cycle d’identité, les rôles, la concurrence et le rejeu de réservation, le journal médical et les livraisons RabbitMQ. Sous `frontend/`, installez les dépendances et exécutez les tests navigateur lorsque Compose est prêt.

```sh
npm ci
npm run build
npx playwright install chromium
npm run test:e2e
```

Le scénario de démonstration est dédié à la pile de développement avec Mailpit et le serveur SOAP fictif. Il crée des comptes et données synthétiques, puis redémarre temporairement le consommateur.

```sh
python infrastructure/scripts/demo.py
```

1. Le patient réserve via le Gateway. La réservation persiste et la notification arrive par RabbitMQ.
2. Le consommateur est arrêté. Cinq réservations remplissent sa file. Le redémarrage permet de vérifier les cinq notifications.
3. Un message invalide contrôlé déclenche trois tentatives relevées dans les journaux, puis arrive en file morte.
4. Deux publications du même `eventId` donnent une notification par destinataire.

Le script vérifie aussi l’activation, l’approbation, le consentement, le refus après révocation, le journal et la réponse locale SOAP.

## Protection des données et vidéo

Le JWT d’accès RS256 dure cinq minutes. Le renouvellement utilise un cookie HttpOnly et un secret à usage unique, dont seule l’empreinte est stockée. Les backends valident leur audience et émetteur et appliquent l’autorisation depuis le JWT. Le dossier vérifie le propriétaire ou, pour un médecin, la relation de soins et le consentement. Les contenus et fichiers sont chiffrés avec AES-256-GCM. Le journal est append-only et l’administrateur accède aux métadonnées d’audit.

Les variables `JITSI_BASE_URL`, `JITSI_DOMAIN`, `JITSI_APP_ID` et `JITSI_APP_SECRET` activent des salles JWT sur une instance Jitsi autohébergée. Une salle est délivrée aux participants d’un rendez-vous confirmé pendant sa fenêtre d’accès. Sans cette configuration, le frontend masque l’action vidéo.

L’adaptateur SOAP utilise `HOSPITAL_WSDL` pour découvrir l’opération `GetPatientReference`. La démonstration Compose pointe vers un mock local à réponse déterministe. L’intégration d’un hôpital requiert un contrat compatible, un endpoint autorisé et les paramètres réseau de l’établissement.

Les clés, les contrôles d’accès et les intégrations Jitsi et SOAP sont décrits dans le [guide de sécurité](docs/security/deployment.md).

## Limites

La configuration Compose est destinée au développement local et exécute une seule instance de chaque service. La disponibilité cible de 99,95 % pendant les consultations suppose de la redondance, des tests de bascule et une mesure sur l’installation cible. La qualification d’une instance Jitsi et d’un SI hospitalier réels relève du déploiement.
