# Protection des données et exploitation

## Identité et autorisation

- Les services valident RS256 via une JWKS interne, avec contrôle d’émetteur, d’audience et d’expiration. Le cookie de renouvellement est HttpOnly et SameSite Strict, Secure en production. Les requêtes de connexion, renouvellement et déconnexion contrôlent l’origine. La session JWT du navigateur reste en mémoire.
- Le renouvellement est rotatif, lié à une famille et stocké sous forme d’empreinte SHA-256 d’un secret aléatoire de 256 bits. Le rejeu d’un jeton consommé révoque sa famille. La déconnexion, la désactivation et le changement du mot de passe révoquent les renouvellements concernés. Un JWT déjà émis arrive à expiration au plus tard cinq minutes après son émission, avec la tolérance d’horloge de Spring Security.
- Les patients s’inscrivent eux-mêmes. Les médecins doivent confirmer leur adresse puis être approuvés. L’administrateur initial vient d’un secret d’amorçage fourni au déploiement.
- Les médecins accèdent au dossier lorsque le consentement du patient et un rendez-vous confirmé ou terminé sont présents. Si le planning est indisponible, le contrôle échoue de façon fermée. Il n’existe pas de voie d’urgence.
- Un enregistrement d’audit couvre l’opération médicale avec acteur, rôle, identifiants, heure, motif déterminé par l’opération, IP, corrélation et résultat. Les écritures médicales, leurs audits de succès et les événements d’audit sont transactionnels. Les échecs sont persistés dans une nouvelle transaction. Les refus d’authentification en amont sont tracés au Gateway.

## Gestion des clés

- Pour développer, Auth crée un fichier privé RSA 3072 au premier démarrage et le conserve dans `jwt-data`. La JWKS expose uniquement les paramètres publics. En production, fournissez un PKCS#8 DER à `JWT_SIGNING_KEY_FILE`, monté en lecture seule et lisible par l’UID 10001. Gérez le fichier depuis le coffre de secrets. Pour une rotation RSA sur cet exemple mono-clé, coordonnez la bascule des instances et le renouvellement des sessions. La rotation progressive avec plusieurs clés publiques requiert un fournisseur d’identité ou une extension de la JWKS.
- `RECORD_KEYS` prend la forme `v1:<base64>,v2:<base64>`, chaque valeur décodant exactement 32 octets. `RECORD_ACTIVE_KEY` désigne la clé des écritures. AES-256-GCM utilise un nonce aléatoire de 96 bits par chiffrement et authentifie l’identifiant de la clé, de l’entrée, du patient et le type. Les fichiers et métadonnées de contenu sont dans le blob chiffré.
- Déployez d’abord le nouveau trousseau incluant l’ancienne clé, puis changez `RECORD_ACTIVE_KEY`. Gardez les anciennes clés disponibles pour les lectures et restaurations. Les entrées modifiées sont rechiffrées à l’écriture. Planifiez une migration de rechiffrement avant de retirer une ancienne clé et testez la restauration de sauvegardes encore chiffrées avec elle.
- Les déclencheurs MySQL rejettent les `UPDATE` et `DELETE` du journal. En production, réservez les droits DDL et `TRIGGER` à l’identité de migration. Limitez l’identité applicative des dossiers à `SELECT, INSERT` sur `record_audit` et aux opérations DML nécessaires sur les autres tables. Exportez les audits par un canal interne vers un stockage d’archivage immuable selon la politique locale.

## Configuration Docker locale

`docker-compose.yml` regroupe les services de développement et de démonstration. Les secrets locaux sont lus depuis `.env`. Mailpit reçoit les e-mails de test et le serveur SOAP fictif fournit les références hospitalières de démonstration.

## Jitsi et SOAP

Jitsi doit être autohébergé sur la zone autorisée. Activez `ENABLE_AUTH=1`, `AUTH_TYPE=jwt`, `ENABLE_GUESTS=0`, `JWT_ALLOW_EMPTY=0` et la vérification de la salle. Alignez `JITSI_APP_ID` et `JITSI_APP_SECRET` sur les identifiants JWT Jitsi et la valeur `JITSI_DOMAIN` sur le sujet accepté par Prosody. Évitez la journalisation des URL contenant le jeton. Les droits de rejoindre sont validés auprès du service Rendez-vous et le jeton de salle expire au bout de 90 secondes ou à la fin de la consultation, selon la première échéance. Un jeton encore valide reste un secret au porteur. [Configuration Docker de Jitsi](https://jitsi.github.io/handbook/docs/devops-guide/devops-guide-docker/)

Le service Dossiers lit le WSDL configuré, choisit l’adresse de service SOAP 1.1 de la même origine, puis transmet l’identifiant du patient à `GetPatientReference`. Les parseurs refusent les DTD et références externes. Les requêtes ont des délais courts et les réponses XML sont plafonnées à 64 Kio. Configurez HTTPS et les mécanismes d’authentification du SI hospitalier dans l’infrastructure cible. Le mock SOAP local renvoie une référence stable à partir d’un UUID et n’accède à aucun dossier réel.

## Disponibilité et résidence des données

Dans le cadre de l’objectif de **99,95 % pendant les heures de consultation**, déployez au moins deux instances par service et par zone disponible, avec sondes de disponibilité et répartition de charge. Préparez une topologie MySQL à bascule avec sauvegardes chiffrées et restaurations chronométrées. Installez un cluster RabbitMQ à trois nœuds, migrez les files métier critiques vers des files quorum et testez l’acheminement durable des lettres mortes. Déployez également plusieurs ponts vidéo et surveillez leur charge.

Les quotas Gateway sont par instance et par IP. Pour des quotas concertés, appliquez une politique distribuée au frontal. Pour permettre aux services métier d’accepter des transactions lors d’une panne RabbitMQ en production, séparez l’indicateur de disponibilité du broker de la préparation HTTP des éditeurs et surveillez l’âge de l’outbox. Pour l’exploitation, mesurez les délais et taux d’erreur des API, les conflits de réservation, les tentatives d’accès refusées, la profondeur des files et la file morte. Ajustez les fenêtres de rétention des sessions, notifications et audits à la politique locale.

Hébergez les données, les sauvegardes, la supervision, les services SMTP, SOAP, Jitsi et la reprise dans la zone territoriale retenue. Chiffrez également les liaisons internes, imposez des comptes techniques à privilège minimal et restreignez les flux sortants. La pile locale valide l’architecture et les scénarios de panne du consommateur. La qualification de production inclut des tests de charge, une revue de sécurité et un exercice de bascule documenté. La ligne OSS Spring Boot 3.5 est en fin de support libre, ce qui demande une ligne maintenue ou un support éditeur pour une exploitation médicale. [Fin du support OSS Spring Boot 3.5](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/)
